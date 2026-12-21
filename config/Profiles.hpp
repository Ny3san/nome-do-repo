#pragma once
#include "Modules.hpp"
#include "vendor/json.hpp"
#include <filesystem>
#include <fstream>
#include <windows.h>
namespace profiles {
// Registry used to validate profile files; tests may substitute fixtures.
inline void(*registrar)(modules::Manager&)=modules::registerModules;
using Json=nlohmann::json;
inline std::filesystem::path path(const std::string& id) {
    if(id.empty() || id.size()>32 || id.find_first_not_of("abcdefghijklmnopqrstuvwxyz0123456789_-")!=std::string::npos)
        throw std::invalid_argument("Invalid profile ID");
    wchar_t base[32768];
    auto n=GetEnvironmentVariableW(L"LOCALAPPDATA",base,32768);
    if(!n || n>=32768) throw std::runtime_error("LOCALAPPDATA unavailable");
    auto dir=std::filesystem::path(base)/L"LocalClient"/L"profiles";
    std::filesystem::create_directories(dir);
    return dir/(id+".json");
}
inline Json encode(const modules::Manager& manager,const std::string& id) {
    Json j={{"schemaVersion",1},{"profileId",id},{"modules",Json::object()}};
    for(auto& [key,s]:manager.preferences())
        j["modules"][key]={{"desiredEnabled",s.requested},{"settings",s.values}};
    return j;
}
inline void decode(modules::Manager& manager,const Json& j,const std::string& id) {
    if(!j.at("schemaVersion").is_number_integer() || j.at("schemaVersion")!=1 || j.at("profileId")!=id || !j.at("modules").is_object())
        throw std::invalid_argument("Unsupported profile format");
    std::map<std::string,modules::Summary> target;
    for(auto& [key,obj]:j.at("modules").items()) {
        if(!obj.at("desiredEnabled").is_boolean() || !obj.at("settings").is_object())
            throw std::invalid_argument("Invalid profile types");
        auto& s=target[key];
        s.requested=obj.at("desiredEnabled").get<bool>();
        for(auto& [name,value]:obj.at("settings").items()) {
            if(!value.is_number_integer() || value<INT_MIN || value>INT_MAX)
                throw std::invalid_argument("Invalid integer");
            s.values[name]=value.get<int>();
        }
    }
    manager.applyProfile(target);
}
inline Json read(const std::filesystem::path& p) {
    if(std::filesystem::file_size(p)>65536) throw std::invalid_argument("Profile too large");
    std::ifstream f(p);
    return Json::parse(f);
}
struct Future : std::runtime_error { Future():runtime_error("Unsupported schema preserved"){} };
inline Json checked(const std::filesystem::path& p,const std::string& id) {
    auto j=read(p);
    if(j.contains("schemaVersion") && j["schemaVersion"]!=1 && j["schemaVersion"]!=0) throw Future();
    if(j.at("schemaVersion")==0) {
        for(auto& [k,v]:j.at("modules").items()) {
            v["desiredEnabled"]=v.at("enabled");
            v.erase("enabled");
        }
        j["schemaVersion"]=1;
    }
    modules::Manager probe;
    registrar(probe);
    decode(probe,j,id);
    return j;
}
inline void saveFile(const modules::Manager& m,std::filesystem::path p,const std::string& id) {
    if(std::filesystem::exists(p)) {
        try {
            auto old=checked(p,id);
            if(old.at("schemaVersion")!=1) throw std::invalid_argument("Preserving unsupported schema");
        } catch(const Future&) { throw; }
        catch(const std::invalid_argument& e) {
            if(std::string(e.what())=="Preserving unsupported schema") throw;
            // Stale profile (e.g. removed modules): keep a copy aside and overwrite.
            auto stale=p; stale+=L".stale";
            std::filesystem::copy_file(p,stale,std::filesystem::copy_options::overwrite_existing);
            std::filesystem::remove(p);
        }
    }
    auto tmp=p; tmp+=L".tmp";
    auto data=encode(m,id).dump(2);
    HANDLE f=CreateFileW(tmp.c_str(),GENERIC_WRITE,0,nullptr,CREATE_ALWAYS,FILE_ATTRIBUTE_NORMAL,nullptr);
    if(f==INVALID_HANDLE_VALUE) throw std::runtime_error("Cannot write profile");
    DWORD written=0;
    bool ok=WriteFile(f,data.data(),(DWORD)data.size(),&written,nullptr) && written==data.size() && FlushFileBuffers(f);
    CloseHandle(f);
    if(!ok) throw std::runtime_error("Profile write failed");
    auto backup=p; backup+=L".bak";
    if(std::filesystem::exists(p) && !CopyFileW(p.c_str(),backup.c_str(),FALSE))
        throw std::runtime_error("Backup failed");
    if(!MoveFileExW(tmp.c_str(),p.c_str(),MOVEFILE_REPLACE_EXISTING|MOVEFILE_WRITE_THROUGH))
        throw std::runtime_error("Profile replacement failed");
    fprintf(stderr,"[profiles] saved %s\n",id.c_str());
}
inline void save(const modules::Manager& m,const std::string& id) { saveFile(m,path(id),id); }
// Loads a profile file chosen by the user. The profile ID comes from the file itself.
inline std::string loadFile(modules::Manager& m,std::filesystem::path p) {
    auto bak=p; bak+=L".bak";
    Json j;
    std::string status="Loaded ";
    std::string id;
    try {
        j=read(p);
        id=j.at("profileId").get<std::string>();
        j=checked(p,id);
        if(read(p).at("schemaVersion")==0) status="Migrated ";
    } catch(const Future&) { throw; }
    catch(...) {
        if(!std::filesystem::exists(bak)) throw std::runtime_error("Missing or invalid profile");
        id=read(bak).at("profileId").get<std::string>();
        j=checked(bak,id);
        auto bad=p; bad+=L".corrupt";
        if(std::filesystem::exists(p)) std::filesystem::rename(p,bad);
        status="Recovered ";
    }
    decode(m,j,id);
    if(status!="Loaded ") saveFile(m,p,id);
    fprintf(stderr,"[profiles] %s%s\n",status.c_str(),id.c_str());
    return status+id;
}
inline std::string load(modules::Manager& m,const std::string& id) {
    auto p=path(id);
    return loadFile(m,p);
}
}
