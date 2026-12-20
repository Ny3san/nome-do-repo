#include "Profiles.hpp"
#include "tests/SampleModules.hpp"
#include <iostream>
int main() {
    profiles::registrar=modules::registerSampleModules;
    modules::Manager m;
    modules::registerSampleModules(m);
    auto original=profiles::encode(m,"test");
    auto j=original;
    j["modules"]["light"]["desiredEnabled"]=true;
    j["modules"]["light"]["settings"]["Brightness %"]=80;
    profiles::decode(m,j,"test");
    if(m.preferences().at("light").values.at("Brightness %")!=80) return 1;
    auto before=profiles::encode(m,"test");
    j["modules"]["light"]["settings"]["Brightness %"]=101;
    try {profiles::decode(m,j,"test"); return 2;} catch(const std::invalid_argument&) {}
    if(profiles::encode(m,"test")!=before) return 3;
    profiles::decode(m,original,"test");
    if(m.preferences().at("light").requested) return 4;
    for(auto id:{"../test","TEST","a/b",""}) {
        try {profiles::path(id); return 5;} catch(const std::invalid_argument&) {}
    }
    j=original; j["schemaVersion"]=2;
    try {profiles::decode(m,j,"test"); return 6;} catch(const std::invalid_argument&) {}
    auto root=std::filesystem::absolute("build/profile-sandbox")/std::to_string(GetCurrentProcessId());
    SetEnvironmentVariableW(L"LOCALAPPDATA",root.c_str());
    auto p=profiles::path("test");
    profiles::save(m,"test");
    m.edit("light","Brightness %",63);
    profiles::save(m,"test");
    std::ofstream(p)<<"{";
    if(profiles::load(m,"test")!="Recovered test" || profiles::encode(m,"test")!=original) return 7;
    auto old=original;
    old["schemaVersion"]=0;
    for(auto& [id,v]:old["modules"].items()){v["enabled"]=v["desiredEnabled"]; v.erase("desiredEnabled");}
    std::ofstream(p)<<old;
    if(profiles::load(m,"test")!="Migrated test" || profiles::read(p)!=original) return 8;
    std::ofstream(p)<<j;
    try {profiles::load(m,"test");return 9;} catch(const profiles::Future&) {}
    if(profiles::read(p)!=j) return 10;
    std::cout<<"PASS disk recovery, migration and future protection\\n";
    std::cout<<"PASS exact application, atomic validation, bounds, paths, schema\n";
}
