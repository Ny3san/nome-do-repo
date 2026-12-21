#pragma once
#include <cstdint>
#include <map>
#include <memory>
#include <optional>
#include <string>
#include <vector>

namespace modules {
using Tick = std::uint64_t;
using Values = std::map<std::string,int>;
struct Snapshot {
    Tick tick, generation;
    bool world;
    int fps;
    unsigned capabilities=0;
    bool focused=true, paused=false, screen=false, ready=true;
};
enum class State { Disabled, Enabling, Enabled, Disabling, Faulted };
enum class Result { Complete, Pending, Failed };
enum class Category { Combat, Movement, Player, Render, Visual, Client };
struct Setting { int min, initial, max; };
struct Spec {
    std::string id, name, description, chord, group;
    Category category=Category::Client;
    unsigned version=1, required=0;
    bool needsWorld=false, needsFocus=false, suspendOnPause=true, suspendOnScreen=false;
    std::vector<std::string> dependencies;
    std::map<std::string,Setting> settings;
    Tick timeout=40;
};
struct Output {
    bool hud=false, alerts=false, sprint=false;
    int gamma=-1;
    // Outline overlays. Kinds: 0 chest, 1 hopper, 2 shulker, 3 spawner.
    unsigned esp=0, espRange=0;
    unsigned espColor[4]={0,0,0,0};   // ARGB
};
struct Context { Tick revision; const Values& values; Output& out; };
struct IModule {
    virtual ~IModule()=default;
    virtual Result beginEnable(Context)=0;
    virtual void onTick(Context,const Snapshot&)=0;
    virtual Result beginDisable(Context)=0;
    // Final cancellation and rollback, including partially acquired resources.
    virtual void cleanup() noexcept=0;
};
using Factory=std::unique_ptr<IModule>(*)();
struct Summary {
    State state=State::Disabled;
    bool requested=false;
    Tick revision=0;
    Values values;
    std::string error;
};
class Manager {
    struct Entry {
        Spec spec;
        Factory factory=nullptr;
        Summary status;
        std::unique_ptr<IModule> instance;
        Tick deadline=0;
        std::optional<bool> ack, request;
        Values edits;
    };
    std::map<std::string,Entry> entries;
    std::vector<std::string> order;
    Tick last=0, generation=0, revision=0;
    bool sealed=false, stopped=false;
    void finish(Entry&) noexcept;
    void fault(Entry&,const char*);
    void transition(Entry&,bool);
    bool dependenciesReady(const Entry&) const;
public:
    Output output;
    std::map<std::string,Summary> preferences() const;
    void applyProfile(const std::map<std::string,Summary>&);
    ~Manager() { shutdown(); }
    void add(Spec,Factory);
    void seal();
    bool request(const std::string&,bool);
    bool edit(const std::string&,const std::string&,int);
    bool acknowledge(const std::string&,Tick,bool);
    bool contains(const std::string& id) const { return entries.count(id)!=0; }
    const std::vector<std::string>& ids() const { return order; }
    const Spec& spec(const std::string& id) const { return entries.at(id).spec; }
    Summary summary(const std::string& id) const { return entries.at(id).status; }
    void tick(const Snapshot&);
    void shutdown() noexcept;
};
void registerModules(Manager&);
}
