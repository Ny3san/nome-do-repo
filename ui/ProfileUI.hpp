#pragma once
#include "Profiles.hpp"
#include "Prefs.hpp"
#include "Dialogs.hpp"
#include "Avatar.hpp"
#include "imgui.h"
#include <filesystem>
// Profile autosave, explicit Save/Load through file dialogs, friends and the avatar.
struct ProfileUI {
    std::string active="default", message="Ready";
    bool started=false,dirty=false,blocked=false;
    Runtime::Clock::time_point deadline,noteUntil;
    Prefs data;
    Avatar avatar;
    bool noteActive() const { return Runtime::Clock::now()<noteUntil; }
    void note(std::string text) {
        message=std::move(text);
        noteUntil=Runtime::Clock::now()+std::chrono::seconds(5);
    }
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
    std::wstring profileDir() const {
        return profiles::path(active).parent_path().wstring();
    }
    void saveAs(Runtime& r) {
        std::wstring out;
        const wchar_t* filter=L"Profile (*.json)\0*.json\0All files (*.*)\0*.*\0";
        if(!dialogs::pick(true,filter,L"Save profile",profileDir(),L"profile.json",out,L"json")) return;
        try {
            auto p=std::filesystem::path(out);
            profiles::saveFile(*r.manager,p,p.stem().string());
            note("Saved "+p.filename().string());
        } catch(const std::exception& e) { note(e.what()); }
    }
    void loadFrom(Runtime& r) {
        std::wstring in;
        const wchar_t* filter=L"Profile (*.json)\0*.json\0All files (*.*)\0*.*\0";
        if(!dialogs::pick(false,filter,L"Load profile",profileDir(),L"",in,nullptr)) return;
        try {
            auto msg=profiles::loadFile(*r.manager,in);
            dirty=blocked=false;
            note(msg);
            change();   // keep the autosaved default profile in step with what was loaded
        } catch(const std::exception& e) { note(e.what()); }
    }
    void chooseAvatar() {
        std::wstring in;
        const wchar_t* filter=L"Images (*.png;*.jpg;*.jpeg;*.bmp)\0*.png;*.jpg;*.jpeg;*.bmp\0";
        if(!dialogs::pick(false,filter,L"Choose profile picture",L"",L"",in,nullptr)) return;
        if(!loadAvatar(in,avatar)) { note("Image could not be read (PNG, JPG or BMP up to 1024 px)"); return; }
        data.avatar=std::filesystem::path(in).string();
        try { prefs::save(data); } catch(const std::exception& e) { note(e.what()); return; }
        note("Profile picture set");
    }
    void clearAvatar() {
        avatar.release();
        data.avatar.clear();
        try { prefs::save(data); } catch(const std::exception& e) { note(e.what()); return; }
        note("Profile picture removed");
    }
    bool dirtyPrefs=false;
    void saveSettings() { dirtyPrefs=true; }
    void flushPrefs() {
        dirtyPrefs=false;
        try { prefs::save(data); } catch(const std::exception& e) { note(e.what()); }
    }
    void addFriend(const std::string& name) {
        if(name.empty() || data.friends.size()>=200) return;
        for(auto& f:data.friends) if(f==name) { note(name+" is already in the list"); return; }
        data.friends.push_back(name);
        try { prefs::save(data); note("Added "+name); } catch(const std::exception& e) { note(e.what()); }
    }
    void removeFriend(size_t index) {
        if(index>=data.friends.size()) return;
        auto name=data.friends[index];
        data.friends.erase(data.friends.begin()+(long)index);
        try { prefs::save(data); note("Removed "+name); } catch(const std::exception& e) { note(e.what()); }
    }
};
static ProfileUI panel;
void profileTick(Runtime& r,bool stop) {
    try {
        if(!panel.started && !stop) {
            panel.started=true;
            panel.data=prefs::load();
            if(!panel.data.avatar.empty()) {
                std::wstring w=std::filesystem::u8path(panel.data.avatar).wstring();
                if(!loadAvatar(w,panel.avatar)) panel.data.avatar.clear();
            }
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
    if(stop) { panel.avatar.release(); panel=ProfileUI{}; }
}
