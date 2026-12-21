#pragma once
// Visual overlays. Modules publish their settings each tick; the Fabric bridge draws the outlines
// in loaded chunks of the private world. Both modules require a local world (capability 1).
#include "Modules.hpp"
#include <algorithm>
#include <memory>

namespace modules {
namespace esp {
struct Feature: IModule {
    Result beginEnable(Context) override { return Result::Complete; }
    Result beginDisable(Context) override { return Result::Complete; }
    void cleanup() noexcept override {}
};
inline unsigned argb(const Values& v,const std::string& kind,int alpha) {
    auto ch=[&](const char* k){ return (unsigned)std::clamp(v.at(kind+" "+k),0,255); };
    return ((unsigned)std::clamp(alpha,0,255)<<24) | (ch("red")<<16) | (ch("green")<<8) | ch("blue");
}
struct Storage: Feature {
    void onTick(Context c,const Snapshot&) override {
        static const char* kinds[3]={"Chest","Hopper","Shulker"};
        int alpha=c.values.at("Opacity");
        for(int k=0;k<3;++k) if(c.values.at(kinds[k])) {
            c.out.esp|=1u<<k;
            c.out.espColor[k]=argb(c.values,kinds[k],alpha);
        }
        c.out.espRange=(std::max)(c.out.espRange,(unsigned)c.values.at("Range"));
    }
};
struct Spawner: Feature {
    void onTick(Context c,const Snapshot&) override {
        c.out.esp|=1u<<3;
        c.out.espColor[3]=argb(c.values,"Spawner",c.values.at("Opacity"));
        c.out.espRange=(std::max)(c.out.espRange,(unsigned)c.values.at("Range"));
    }
};
template<class T> inline std::unique_ptr<IModule> create() { return std::make_unique<T>(); }

inline void add(Manager& manager) {
    Spec storage;
    storage.id="storage_esp"; storage.name="StorageESP"; storage.category=Category::Visual;
    storage.description="Outlines chests, hoppers and shulker boxes"; storage.group="Containers";
    storage.required=1; storage.needsWorld=true; storage.suspendOnPause=false;
    storage.settings={{"Chest",{0,1,1}},{"Hopper",{0,1,1}},{"Shulker",{0,1,1}},
        {"Chest red",{0,255,255}},{"Chest green",{0,170,255}},{"Chest blue",{0,0,255}},
        {"Hopper red",{0,160,255}},{"Hopper green",{0,160,255}},{"Hopper blue",{0,160,255}},
        {"Shulker red",{0,200,255}},{"Shulker green",{0,80,255}},{"Shulker blue",{0,255,255}},
        {"Opacity",{0,230,255}},{"Range",{8,96,256}}};
    storage.settings.at("Chest green").initial=170;
    storage.settings.at("Hopper red").initial=160; storage.settings.at("Hopper green").initial=160;
    storage.settings.at("Hopper blue").initial=160;
    storage.settings.at("Shulker red").initial=200; storage.settings.at("Shulker green").initial=80;
    storage.settings.at("Shulker blue").initial=255;
    manager.add(storage,create<Storage>);

    Spec spawner;
    spawner.id="spawner_finder"; spawner.name="SpawnerFinder"; spawner.category=Category::Visual;
    spawner.description="Outlines mob spawners"; spawner.group="Spawners";
    spawner.required=1; spawner.needsWorld=true; spawner.suspendOnPause=false;
    spawner.settings={{"Spawner red",{0,0,255}},{"Spawner green",{0,220,255}},{"Spawner blue",{0,255,255}},
        {"Opacity",{0,230,255}},{"Range",{8,128,256}}};
    spawner.settings.at("Spawner red").initial=0;
    spawner.settings.at("Spawner green").initial=220;
    spawner.settings.at("Spawner blue").initial=255;
    manager.add(spawner,create<Spawner>);
}
}
}
