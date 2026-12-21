#include "core.hpp"
#include "Profiles.hpp"
#include "imgui.h"
#include "backends/imgui_impl_opengl3.h"
#include <chrono>
#include <windows.h>
#include <GL/gl.h>
static ImGuiContext* context;
static bool ready;
bool ui_ready() { return context != nullptr && ready; }
#include "ProfileUI.hpp"
#include "ClientMenu.hpp"
void sendInput(int code) {
    if(!context) return;
    auto old=ImGui::GetCurrentContext();
    ImGui::SetCurrentContext(context);
    auto& io=ImGui::GetIO();
    if(code>0 && code<128) io.AddInputCharacter(code);
    else {
        auto k=code==-259?ImGuiKey_Backspace:code==-257?ImGuiKey_Enter:code==-263?ImGuiKey_LeftArrow:code==-262?ImGuiKey_RightArrow:ImGuiKey_Delete;
        io.AddKeyEvent(k,true);
        io.AddKeyEvent(k,false);
    }
    ImGui::SetCurrentContext(old);
}
void cleanup() {
    if (!context) return;
    auto old=ImGui::GetCurrentContext();
    ImGui::SetCurrentContext(context);
    if (ready) ImGui_ImplOpenGL3_Shutdown();
    ImGui::DestroyContext(context);
    if (old!=context) ImGui::SetCurrentContext(old);
    context=nullptr;
    ready=false;
}
bool draw(Runtime& r,int w,int h,double x,double y,bool down,bool open) {
    if (!open || w<=0 || h<=0) return false;
    auto old=ImGui::GetCurrentContext();
    if (!context) {
        context=ImGui::CreateContext();
        ImGui::SetCurrentContext(context);
        ImGui::GetIO().IniFilename=nullptr;
        auto& s=ImGui::GetStyle();
        s.WindowPadding={0,0};
        s.WindowBorderSize=0;
        s.Colors[ImGuiCol_TextSelectedBg]={.35f,.37f,.40f,.55f};
        ui::loadFonts(ImGui::GetIO());
        ready=ImGui_ImplOpenGL3_Init("#version 150");
    }
    ImGui::SetCurrentContext(context);
    if (!ready) { ImGui::SetCurrentContext(old); return false; }
    auto& io=ImGui::GetIO();
    io.DisplaySize={(float)w,(float)h};
    using Clock=std::chrono::steady_clock;
    static auto last=Clock::now();
    auto now=Clock::now();
    io.DeltaTime=std::chrono::duration<float>(now-last).count();
    if (io.DeltaTime<=0 || io.DeltaTime>0.25f) io.DeltaTime=1.f/60;
    last=now;
    io.AddMousePosEvent((float)x,(float)y);
    io.AddMouseButtonEvent(0,open && down);
    // The backend uploads its font atlas on the first frame. Minecraft's
    // sub-image uploads can leave nonzero source offsets on this context.
    if (!io.Fonts->IsBuilt()) {
        const GLenum fields[]={GL_UNPACK_ROW_LENGTH,GL_UNPACK_SKIP_PIXELS,
                               GL_UNPACK_SKIP_ROWS,GL_UNPACK_ALIGNMENT};
        GLint saved[4];
        for (int i=0;i<4;++i) {
            glGetIntegerv(fields[i],&saved[i]);
            glPixelStorei(fields[i],i==3?1:0);
        }
        fprintf(stderr,"[localclient] atlas unpack row=%d skipX=%d skipY=%d alignment=%d\n",
                saved[0],saved[1],saved[2],saved[3]);
        ImGui_ImplOpenGL3_NewFrame();
        for (int i=0;i<4;++i) glPixelStorei(fields[i],saved[i]);
    } else {
        ImGui_ImplOpenGL3_NewFrame();
    }
    ImGui::NewFrame();
    bool stop=false;
    if (r.manager && r.ticks) stop=ui::menu(r,w,h);
    ImGui::Render();
    ImGui_ImplOpenGL3_RenderDrawData(ImGui::GetDrawData());
    ImGui::SetCurrentContext(old);
    return stop;
}





