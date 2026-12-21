#pragma once
// Client preferences that are not module settings: friends and the chosen avatar image.
#include "vendor/json.hpp"
#include <filesystem>
#include <algorithm>
#include <fstream>
#include <stdexcept>
#include <string>
#include <vector>
#include <windows.h>

struct Prefs {
    std::vector<std::string> friends;
    std::string avatar; // UTF-8 path of a local image chosen by the user
    int translucency=51; // backdrop darkness behind the menu, 0..100 %
    int guiScale=100;    // menu size, 50..150 %
    bool fog=true;       // drifting background specks
    bool styles=true;    // card shadow behind the menu
};

namespace prefs {
inline std::filesystem::path file() {
    wchar_t base[32768];
    auto n=GetEnvironmentVariableW(L"LOCALAPPDATA",base,32768);
    if(!n || n>=32768) throw std::runtime_error("LOCALAPPDATA unavailable");
    auto dir=std::filesystem::path(base)/L"LocalClient";
    std::filesystem::create_directories(dir);
    return dir/L"prefs.json";
}
// Missing or damaged files fall back to defaults; they never block the UI.
inline Prefs load() {
    Prefs p;
    try {
        auto f=file();
        if(!std::filesystem::exists(f) || std::filesystem::file_size(f)>65536) return p;
        std::ifstream in(f);
        auto j=nlohmann::json::parse(in);
        if(j.contains("friends") && j["friends"].is_array())
            for(auto& v:j["friends"]) if(v.is_string() && p.friends.size()<200) p.friends.push_back(v.get<std::string>());
        if(j.contains("avatar") && j["avatar"].is_string()) p.avatar=j["avatar"].get<std::string>();
        auto num=[&](const char* k,int lo,int hi,int& out){ if(j.contains(k) && j[k].is_number_integer()) out=std::clamp(j[k].get<int>(),lo,hi); };
        auto flag=[&](const char* k,bool& out){ if(j.contains(k) && j[k].is_boolean()) out=j[k].get<bool>(); };
        num("translucency",0,100,p.translucency);
        num("guiScale",50,150,p.guiScale);
        flag("fog",p.fog);
        flag("styles",p.styles);
    } catch(...) {}
    return p;
}
inline void save(const Prefs& p) {
    nlohmann::json j={{"schemaVersion",1},{"friends",p.friends},{"avatar",p.avatar},
        {"translucency",p.translucency},{"guiScale",p.guiScale},{"fog",p.fog},{"styles",p.styles}};
    auto f=file();
    auto tmp=f; tmp+=L".tmp";
    {
        std::ofstream out(tmp,std::ios::trunc);
        out<<j.dump(2);
        if(!out) throw std::runtime_error("Cannot write preferences");
    }
    if(!MoveFileExW(tmp.c_str(),f.c_str(),MOVEFILE_REPLACE_EXISTING|MOVEFILE_WRITE_THROUGH))
        throw std::runtime_error("Preferences replacement failed");
}
}
