#include "core.hpp"
#include "tests/SampleModules.hpp"
#include <iostream>
#include <stdexcept>
using namespace modules;
#define CHECK(expr) do { if (!(expr)) throw std::runtime_error(#expr); } while(false)

namespace {
std::string events;
int live=0, created=0, observed=0;
Result start=Result::Complete, stopResult=Result::Complete;
bool throws=false;
template<char Id>
struct Probe final: IModule {
    Result beginEnable(Context) override {
        ++live;
        events+='+'; events+=Id;
        return start;
    }
    void onTick(Context ctx,const Snapshot&) override {
        if (throws && Id=='A') throw std::runtime_error("test fault");
        events+=Id;
        observed=ctx.values.at("size");
    }
    Result beginDisable(Context) override {
        events+='-'; events+=Id;
        return stopResult;
    }
    void cleanup() noexcept override { --live; }
};
template<char Id>
std::unique_ptr<IModule> make() { ++created; return std::make_unique<Probe<Id>>(); }
Spec spec(std::string id="a") {
    Spec s;
    s.name=s.id=id;
    s.settings["size"]={1,2,5};
    s.timeout=3;
    return s;
}
template<class F> void invalid(F f) {
    try { f(); } catch (const std::invalid_argument&) { return; }
    throw std::runtime_error("invalid catalog accepted");
}
void registry() {
    Manager m;
    m.add(spec(),make<'A'>);
    invalid([&]{m.add(spec(),make<'A'>);});
    invalid([&]{m.add(spec("b"),nullptr);});
    auto b=spec("b");
    b.settings["size"].initial=8;
    invalid([&]{m.add(b,make<'B'>);});
    b=spec("b");
    b.category=static_cast<Category>(99);
    invalid([&]{m.add(b,make<'B'>);});
    b=spec("b");
    b.dependencies={"c"};
    m.add(b,make<'B'>);
    invalid([&]{m.seal();});
    auto c=spec("c");
    c.dependencies={"b"};
    m.add(c,make<'C'>);
    invalid([&]{m.seal();});
    CHECK(created==0);
}
void ordering() {
    Manager m;
    auto a=spec();
    a.dependencies={"b"};
    m.add(a,make<'A'>);
    m.add(spec("b"),make<'B'>);
    m.seal();
    CHECK(created==0);
    CHECK(m.request("a",true) && m.request("b",true));
    Snapshot s{1,1,true,60};
    m.tick(s); m.tick(s);
    CHECK(events=="+BB+AA");
    CHECK(m.edit("a","size",3) && m.edit("a","size",5));
    CHECK(!m.edit("a","size",6) && !m.edit("a","bad",1));
    CHECK(m.summary("a").values.at("size")==2);
    s.tick=12; m.tick(s);
    CHECK(events=="+BB+AABA" && observed==5);
    m.request("b",false);
    s.tick++; m.tick(s);
    CHECK(events=="+BB+AABA-A-B" && live==0);
    m.request("b",false); s.tick++; m.tick(s);
    CHECK(events=="+BB+AABA-A-B");
}
void asynchronous() {
    Manager m;
    m.add(spec(),make<'A'>); m.seal();
    start=stopResult=Result::Pending;
    auto step=[&](Tick t){m.tick({t,1,true,60});};
    m.request("a",true); step(1);
    auto old=m.summary("a").revision;
    CHECK(m.summary("a").state==State::Enabling);
    CHECK(m.acknowledge("a",old,true));
    m.request("a",false); step(2);
    CHECK(!m.acknowledge("a",old,true));
    auto d=m.summary("a");
    CHECK(d.state==State::Disabling && m.acknowledge("a",d.revision,true));
    step(3);
    CHECK(live==0 && events=="+A-A");
    m.request("a",true); step(4);
    CHECK(!m.acknowledge("a",old,true));
    CHECK(m.acknowledge("a",m.summary("a").revision,true));
    step(5);
    CHECK(m.summary("a").state==State::Enabled);
    m.request("a",false); step(6); step(9);
    CHECK(live==0 && m.summary("a").error=="transition timeout");
    m.request("a",true); step(10); step(13);
    CHECK(live==0 && m.summary("a").state==State::Disabled);
}
void faults() {
    Manager m;
    m.add(spec(),make<'A'>); m.add(spec("b"),make<'B'>); m.seal();
    start=Result::Failed;
    m.request("a",true); m.tick({1,1,true,60});
    CHECK(live==0 && m.summary("a").error=="enable failed");
    start=Result::Complete;
    throws=true;
    m.request("a",true); m.request("b",true); m.tick({2,1,true,60});
    CHECK(live==1 && m.summary("a").error=="tick exception" && events.back()=='B');
    m.shutdown(); m.shutdown();
    CHECK(!m.request("a",true) && live==0);
}
void conditions() {
    Manager m;
    auto a=spec();
    a.needsWorld=a.needsFocus=a.suspendOnScreen=true;
    a.required=1;
    m.add(a,make<'A'>); m.seal();
    Snapshot s{0,1,true,60,1};
    auto step=[&]{++s.tick; m.tick(s);};
    m.request("a",true); step();
    s.paused=true; step(); s.paused=false; s.screen=true; step();
    CHECK(events=="+AA");
    s.screen=false; ++s.generation; step(); CHECK(!live);
    m.request("a",true); step(); CHECK(live);
    s.focused=false; step(); CHECK(!live);
    s.focused=true; m.request("a",true); step(); CHECK(live);
    s.world=false; step(); CHECK(!live);
    s.world=true; m.request("a",true); step(); CHECK(live);
    s.capabilities=0; step(); CHECK(!live);
}
void integration() {
    Manager m;
    registerSampleModules(m);
    CHECK(!m.request("gameplay",true));
    Runtime r;
    r.manager=&m;
    r.tick(true,60); CHECK(r.world && r.fps==60 && r.ticks==1);
    r.tick(false,0); CHECK(!r.world && !r.fps && r.ticks==2);
}
void features() {
    Manager m;
    registerSampleModules(m);
    Runtime r;
    r.manager=&m;
    for(auto& id:m.ids()) CHECK(m.request(id,true));
    CHECK(r.tick(true,60,1,true,false,false,3)==357);
    CHECK(r.output.hud && r.output.alerts && r.notices.size()==4);
    CHECK(!m.edit("light","Brightness %",101));
    CHECK(m.edit("light","Brightness %",70));
    CHECK(r.tick(true,60,1,true,false,false,1)==71);
    CHECK(r.tick(true,60,1,true,false,true,3)==71);
    CHECK(r.tick(true,60,1,true,true,false,3)==71);
    CHECK(r.tick(true,60,1,false,false,false,3)==71);
    CHECK(!m.summary("run").requested);
    CHECK(r.tick(true,60,1,true,false,false,5)==0);
    CHECK(!m.summary("light").requested);
    m.request("light",true);
    m.request("run",true);
    CHECK(r.tick(true,60,1,true,false,false,3)==327);
    CHECK(r.tick(true,60,2,true,false,false,3)==0);
    m.request("run",true); m.request("light",true);
    CHECK(r.tick(true,60,2,true,false,false,0)==0);
    CHECK(!m.summary("run").requested && !m.summary("light").requested);
    m.request("alerts",false); m.request("hud",false);
    r.tick(false,0,3);
    CHECK(!r.output.alerts && !r.output.hud);
    for(int i=0;i<10;++i) r.notify(std::to_string(i));
    r.notify("9");
    CHECK(r.notices.size()==8 && r.notices.front().text=="2");
}
void pendingShutdown() {
    Manager m;
    m.add(spec(),make<'A'>);
    m.seal();
    Runtime r;
    r.manager=&m;
    start=stopResult=Result::Pending;
    m.request("a",true);
    r.tick(true,90);
    auto rev=m.summary("a").revision;
    CHECK(live==1 && m.summary("a").state==State::Enabling);
    m.edit("a","size",4);
    m.shutdown();
    m.shutdown();
    CHECK(!m.acknowledge("a",rev,true));
    r.tick(true,90);
    CHECK(events=="+A-A" && live==0);
    CHECK(m.summary("a").values.at("size")==2);
}
}
int main() {
    for (auto test:{registry,ordering,asynchronous,faults,conditions,integration,pendingShutdown,features}) {
        events.clear(); throws=false; start=stopResult=Result::Complete;
        test();
        CHECK(live==0);
    }
    std::cout<<"PASS registry, ordering/edits, async, rollback, conditions, runtime, pending shutdown, M5 features\n";
}
