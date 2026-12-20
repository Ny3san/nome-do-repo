#pragma once
#include "Modules.hpp"
// Test-only fixtures: the production registry is intentionally empty.
namespace modules {
namespace sample {
struct Feature: IModule {
    Result beginEnable(Context) override { return Result::Complete; }
    Result beginDisable(Context) override { return Result::Complete; }
    void cleanup() noexcept override {}
};
struct Hud: Feature {
    void onTick(Context c,const Snapshot&) override { c.out.hud=true; }
};
struct Alerts: Feature {
    void onTick(Context c,const Snapshot&) override { c.out.alerts=true; }
};
struct Brightness: Feature {
    void onTick(Context c,const Snapshot&) override { c.out.gamma=c.values.at("Brightness %"); }
};
struct Sprint: Feature {
    void onTick(Context c,const Snapshot& s) override { c.out.sprint=(s.capabilities & 2)!=0; }
};
template<class T> inline std::unique_ptr<IModule> create() { return std::make_unique<T>(); }
}
inline void registerSampleModules(Manager& manager) {
using namespace sample;
    Spec hud;
    hud.id="hud"; hud.name="Session HUD"; hud.suspendOnPause=false;
    hud.settings={{"Scale %",{75,125,200}},{"Opacity %",{10,85,100}},
                  {"X %",{0,0,100}},{"Y %",{0,0,100}},{"Right",{0,0,1}},{"FPS",{0,1,1}},{"Ticks",{0,1,1}},{"Age",{0,0,1}}};
    manager.add(hud,create<Hud>);
    Spec alerts;
    alerts.id="alerts"; alerts.name="Notifications"; alerts.suspendOnPause=false;
    alerts.settings={{"X %",{0,100,100}},{"Y %",{0,0,100}},{"Rows",{1,4,4}},{"List",{0,1,1}},{"Bottom",{0,0,1}},
                     {"Descriptions",{0,0,1}},{"Local only",{0,0,1}},{"Reverse",{0,0,1}}};
    manager.add(alerts,create<Alerts>);
    Spec light;
    light.id="light"; light.name="Brightness"; light.category=Category::Visual;
    light.required=1; light.needsWorld=true; light.suspendOnPause=false;
    light.settings={{"Brightness %",{0,100,100}}};
    manager.add(light,create<Brightness>);
    Spec run;
    run.id="run"; run.name="Auto sprint"; run.category=Category::Movement;
    run.required=1; run.needsWorld=run.needsFocus=run.suspendOnScreen=true;
    manager.add(run,create<Sprint>);
    manager.seal();
}
}

