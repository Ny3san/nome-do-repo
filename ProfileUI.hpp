#pragma once
#include "Profiles.hpp"
#include "imgui.h"
struct ProfileUI {
    std::string active="default", message="Ready";
    char name[33]="default";
    bool started=false,dirty=false,blocked=false;
    Runtime::Clock::time_point deadline,noteUntil;
    bool noteActive() const { return Runtime::Clock::now()<noteUntil; }
    void change() {
        dirty=true;
        deadline=Runtime::Clock::now()+std::chrono::milliseconds(750);
    }
    void flush(Runtime& r) {
        if(!dirty || blocked) return;
        profiles::save(*r.manager,active);
        message="Saved "+active;
        dirty=false;
    }
    void select(Runtime& r,bool write) {
        noteUntil=Runtime::Clock::now()+std::chrono::seconds(5);
        try {
            std::string id=name;
            if(id!=active) flush(r);
            if(write) {
                profiles::save(*r.manager,id);
                message="Saved "+id;
            } else message=profiles::load(*r.manager,id);
            active=id;
            dirty=blocked=false;
        } catch(const std::exception& e) { message=e.what(); }
    }
};
static ProfileUI panel;
void profileTick(Runtime& r,bool stop) {
    try {
        if(!panel.started && !stop) {
            panel.started=true;
            auto p=profiles::path(panel.active);
            if(std::filesystem::exists(p) || std::filesystem::exists(p.wstring()+L".bak"))
                panel.message=profiles::load(*r.manager,panel.active);
        }
        if(stop || (panel.dirty && Runtime::Clock::now()>=panel.deadline)) panel.flush(r);
    } catch(const std::exception& e) {
        panel.blocked=true;
        panel.message=e.what();
        fprintf(stderr,"[profiles] %s\n",e.what());
    }
    if(stop) panel=ProfileUI{};
}
