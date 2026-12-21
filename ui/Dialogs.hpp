#pragma once
// Standard Windows open/save dialogs. They are modal, so they run on the render thread.
#include <windows.h>
#include <commdlg.h>
#include <string>

namespace dialogs {
inline bool pick(bool save,const wchar_t* filter,const wchar_t* title,const std::wstring& dir,
                 const std::wstring& name,std::wstring& out,const wchar_t* defExt) {
    wchar_t buf[MAX_PATH]={0};
    wcsncpy_s(buf,name.c_str(),MAX_PATH-1);
    OPENFILENAMEW o{};
    o.lStructSize=sizeof o;
    o.hwndOwner=GetActiveWindow();
    o.lpstrFilter=filter;
    o.lpstrFile=buf;
    o.nMaxFile=MAX_PATH;
    o.lpstrInitialDir=dir.c_str();
    o.lpstrTitle=title;
    o.lpstrDefExt=defExt;
    o.Flags=OFN_NOCHANGEDIR|OFN_PATHMUSTEXIST|(save?OFN_OVERWRITEPROMPT:OFN_FILEMUSTEXIST);
    bool ok=save?GetSaveFileNameW(&o)!=0:GetOpenFileNameW(&o)!=0;
    if(ok) out=buf;
    return ok;
}
}
