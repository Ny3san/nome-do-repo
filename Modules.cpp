#include "Modules.hpp"
#include <stdexcept>
#include <set>
#include <utility>

namespace modules {
std::map<std::string,Summary> Manager::preferences() const {
    std::map<std::string,Summary> result;
    for (auto& [id,e]:entries) {
        auto s=e.status;
        if(e.request) s.requested=*e.request;
        for(auto& [k,v]:e.edits) s.values[k]=v;
        result[id]=s;
    }
    return result;
}
void Manager::applyProfile(const std::map<std::string,Summary>& target) {
    if (!sealed || stopped) throw std::logic_error("registry unavailable");
    for(auto& [id,s]:target) {
        if(!entries.count(id)) throw std::invalid_argument("unknown module");
        for(auto& [k,v]:s.values) {
            auto it=entries.at(id).spec.settings.find(k);
            if(it==entries.at(id).spec.settings.end() || v<it->second.min || v>it->second.max)
                throw std::invalid_argument("invalid setting");
        }
    }
    for(auto& [id,e]:entries) {
        auto it=target.find(id);
        e.request=it!=target.end() && it->second.requested;
        e.edits.clear();
        for(auto& [k,s]:e.spec.settings)
            e.edits[k]=it!=target.end() && it->second.values.count(k)?it->second.values.at(k):s.initial;
    }
}
void Manager::add(Spec spec,Factory factory) {
    if (sealed || stopped || !factory || spec.id.empty() || spec.name.empty() ||
        !spec.version || !spec.timeout || spec.category<Category::Combat ||
        spec.category>Category::Client || entries.count(spec.id))
        throw std::invalid_argument("invalid module: "+spec.id);
    Entry e;
    for (auto& [key,s]:spec.settings) {
        if (key.empty() || s.initial<s.min || s.initial>s.max)
            throw std::invalid_argument("invalid default: "+key);
        e.status.values[key]=s.initial;
    }
    e.spec=spec;
    e.factory=factory;
    entries.emplace(spec.id,std::move(e));
}

void Manager::seal() {
    if (sealed || stopped) throw std::logic_error("closed registry");
    std::set<std::string> done, visiting;
    std::vector<std::string> sorted;
    auto visit=[&](auto& self,const std::string& id)->void {
        if (done.count(id)) return;
        if (!entries.count(id)) throw std::invalid_argument("missing dependency: "+id);
        if (!visiting.insert(id).second) throw std::invalid_argument("dependency cycle: "+id);
        for (auto& dep:entries.at(id).spec.dependencies) self(self,dep);
        visiting.erase(id);
        done.insert(id);
        sorted.push_back(id);
    };
    for (auto& item:entries) visit(visit,item.first);
    order=std::move(sorted);
    sealed=true;
}

// All calls are serialized by the runtime gate. One pending value per key.
bool Manager::request(const std::string& id,bool enabled) {
    if (!sealed || stopped || !entries.count(id)) return false;
    entries.at(id).request=enabled;
    return true;
}
bool Manager::edit(const std::string& id,const std::string& key,int value) {
    if (!sealed || stopped || !entries.count(id)) return false;
    auto& e=entries.at(id);
    auto it=e.spec.settings.find(key);
    if (it==e.spec.settings.end() || value<it->second.min || value>it->second.max) return false;
    e.edits[key]=value;
    return true;
}
bool Manager::acknowledge(const std::string& id,Tick owner,bool ok) {
    if (stopped || !entries.count(id)) return false;
    auto& e=entries.at(id);
    auto& s=e.status;
    if (owner!=s.revision || e.ack || (s.state!=State::Enabling && s.state!=State::Disabling))
        return false;
    e.ack=ok;
    return true;
}
void Manager::finish(Entry& e) noexcept {
    if (e.instance) e.instance->cleanup();
    e.instance.reset();
    e.ack.reset();
    e.status.state=State::Disabled;
}
void Manager::fault(Entry& e,const char* reason) {
    e.status.state=State::Faulted;
    e.status.error=reason;
    e.status.requested=false;
    finish(e);
}
void Manager::transition(Entry& e,bool enable) {
    auto& s=e.status;
    s.state=enable?State::Enabling:State::Disabling;
    s.revision=++revision;
    e.deadline=last+e.spec.timeout;
    e.ack.reset();
    try {
        if (enable) {
            s.error.clear();
            e.instance=e.factory();
            if (!e.instance) return fault(e,"empty factory result");
        }
        Context ctx{s.revision,s.values,output};
        auto r=enable?e.instance->beginEnable(ctx):e.instance->beginDisable(ctx);
        if (r==Result::Failed) return fault(e,enable?"enable failed":"disable failed");
        if (r==Result::Complete) {
            if (enable) s.state=State::Enabled;
            else finish(e);
        }
    } catch (...) { fault(e,enable?"enable exception":"disable exception"); }
}
bool Manager::dependenciesReady(const Entry& e) const {
    for (auto& dep:e.spec.dependencies)
        if (entries.at(dep).status.state!=State::Enabled) return false;
    return true;
}
void Manager::tick(const Snapshot& snap) {
    if (!sealed || stopped || snap.tick<=last) return;
    output={};
    last=snap.tick;
    const bool changed=generation!=snap.generation;
    generation=snap.generation;
    for (auto& [id,e]:entries) {
        if (e.request) e.status.requested=*e.request;
        e.request.reset();
        for (auto& [key,value]:e.edits) e.status.values.at(key)=value;
        e.edits.clear();
        auto& p=e.spec;
        if (!e.status.requested) continue;
        const char* reason=nullptr;
        if (!snap.ready) reason="runtime unavailable";
        else if ((snap.capabilities&p.required)!=p.required) reason="missing capability";
        else if (p.needsWorld && (!snap.world || (changed && e.instance))) reason="world unavailable or changed";
        else if (p.needsFocus && !snap.focused) reason="focus lost";
        if (reason) {
            e.status.requested=false;
            e.status.error=reason;
        }
    }
    // Propagate cancellation before tearing down dependents in reverse order.
    for (auto& id:order) {
        auto& e=entries.at(id);
        for (auto& dep:e.spec.dependencies)
            if (e.status.requested && !entries.at(dep).status.requested) {
                e.status.requested=false;
                e.status.error="dependency unavailable: "+dep;
            }
    }
    for (auto it=order.rbegin();it!=order.rend();++it) {
        auto& e=entries.at(*it);
        auto& s=e.status;
        if (!s.requested && (s.state==State::Enabled || s.state==State::Enabling))
            transition(e,false);
        if (s.state!=State::Disabling && s.state!=State::Enabling) continue;
        if (last>=e.deadline) fault(e,"transition timeout");
        else if (e.ack) {
            if (!*e.ack) fault(e,"transition rejected");
            else if (s.state==State::Disabling) finish(e);
            else { s.state=State::Enabled; e.ack.reset(); }
        }
    }
    for (auto& id:order) {
        auto& e=entries.at(id);
        auto& s=e.status;
        if (!s.requested || s.state==State::Disabling) continue;
        if (!dependenciesReady(e)) {
            if (e.instance) fault(e,"dependency lost");
            else s.error="waiting for dependency";
            continue;
        }
        if (s.state==State::Disabled) transition(e,true);
        if (s.state!=State::Enabled || (snap.paused && e.spec.suspendOnPause) ||
            (snap.screen && e.spec.suspendOnScreen)) continue;
        try { e.instance->onTick({s.revision,s.values,output},snap); }
        catch (...) { fault(e,"tick exception"); }
    }
}
void Manager::shutdown() noexcept {
    if (stopped) return;
    stopped=true;
    output={};
    for (auto it=order.rbegin();it!=order.rend();++it) {
        auto& e=entries.at(*it);
        e.status.requested=false;
        e.request.reset();
        e.edits.clear();
        if (e.instance && e.status.state!=State::Disabling)
            try { e.instance->beginDisable({++revision,e.status.values,output}); } catch (...) {}
        finish(e);
    }
}
}
