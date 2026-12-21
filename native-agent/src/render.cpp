#include "core.hpp"
#include "Profiles.hpp"
#include "imgui.h"
#include "backends/imgui_impl_opengl3.h"
#include <chrono>
#include <windows.h>
#include <GL/gl.h>
#include <mutex>
#include <cstring>
static ImGuiContext* context;
static bool ready;
bool ui_ready() { return context != nullptr && ready; }
#include "ProfileUI.hpp"
#include "ClientMenu.hpp"

// Raw window input (keyboard, wheel, focus) captured by the native WndProc
// subclass in dllmain.cpp and translated into ImGui events in draw(). Keeping
// the queue outside ImGui avoids touching the context outside the render frame.
struct PendingInput {
    int kind;   // 0=key, 1=char, 2=wheel, 3=focus
    int value;  // virtual key, UTF-16 code unit
    float amount;
    bool down;
};
static std::mutex pending_mutex;
static PendingInput pending[128];
static int pending_count = 0;

static void push_pending(int kind, int value, float amount, bool down) {
    std::lock_guard<std::mutex> lock(pending_mutex);
    if (pending_count >= (int)(sizeof(pending) / sizeof(pending[0]))) return;
    pending[pending_count++] = {kind, value, amount, down};
}
void queueKey(int vk, bool down) { push_pending(0, vk, 0.f, down); }
void queueChar(unsigned int ch) { push_pending(1, (int)ch, 0.f, false); }
void queueWheel(float dy) { push_pending(2, 0, dy, false); }
void queueFocus(bool focused) { push_pending(3, 0, 0.f, focused); }
void clearInputQueue() {
    std::lock_guard<std::mutex> lock(pending_mutex);
    pending_count = 0;
}

static ImGuiKey map_virtual_key(int vk) {
    if (vk >= 'A' && vk <= 'Z') return (ImGuiKey)(ImGuiKey_A + (vk - 'A'));
    if (vk >= '0' && vk <= '9') return (ImGuiKey)(ImGuiKey_0 + (vk - '0'));
    if (vk >= VK_NUMPAD0 && vk <= VK_NUMPAD9) return (ImGuiKey)(ImGuiKey_Keypad0 + (vk - VK_NUMPAD0));
    if (vk >= VK_F1 && vk <= VK_F12) return (ImGuiKey)(ImGuiKey_F1 + (vk - VK_F1));
    switch (vk) {
        case VK_TAB: return ImGuiKey_Tab;
        case VK_LEFT: return ImGuiKey_LeftArrow;
        case VK_RIGHT: return ImGuiKey_RightArrow;
        case VK_UP: return ImGuiKey_UpArrow;
        case VK_DOWN: return ImGuiKey_DownArrow;
        case VK_PRIOR: return ImGuiKey_PageUp;
        case VK_NEXT: return ImGuiKey_PageDown;
        case VK_HOME: return ImGuiKey_Home;
        case VK_END: return ImGuiKey_End;
        case VK_INSERT: return ImGuiKey_Insert;
        case VK_DELETE: return ImGuiKey_Delete;
        case VK_BACK: return ImGuiKey_Backspace;
        case VK_SPACE: return ImGuiKey_Space;
        case VK_RETURN: return ImGuiKey_Enter;
        case VK_ESCAPE: return ImGuiKey_Escape;
        case VK_CAPITAL: return ImGuiKey_CapsLock;
        case VK_SHIFT: return ImGuiKey_LeftShift;
        case VK_CONTROL: return ImGuiKey_LeftCtrl;
        case VK_MENU: return ImGuiKey_LeftAlt;
        case VK_APPS: return ImGuiKey_Menu;
        case VK_OEM_1: return ImGuiKey_Semicolon;
        case VK_OEM_PLUS: return ImGuiKey_Equal;
        case VK_OEM_COMMA: return ImGuiKey_Comma;
        case VK_OEM_MINUS: return ImGuiKey_Minus;
        case VK_OEM_PERIOD: return ImGuiKey_Period;
        case VK_OEM_2: return ImGuiKey_Slash;
        case VK_OEM_3: return ImGuiKey_GraveAccent;
        case VK_OEM_4: return ImGuiKey_LeftBracket;
        case VK_OEM_5: return ImGuiKey_Backslash;
        case VK_OEM_6: return ImGuiKey_RightBracket;
        case VK_OEM_7: return ImGuiKey_Apostrophe;
        case VK_MULTIPLY: return ImGuiKey_KeypadMultiply;
        case VK_ADD: return ImGuiKey_KeypadAdd;
        case VK_SUBTRACT: return ImGuiKey_KeypadSubtract;
        case VK_DECIMAL: return ImGuiKey_KeypadDecimal;
        case VK_DIVIDE: return ImGuiKey_KeypadDivide;
        default: return ImGuiKey_None;
    }
}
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
    }
    ImGui::SetCurrentContext(context);
    if (!ready) ready=ImGui_ImplOpenGL3_Init("#version 150");
    if (!ready) { ImGui::SetCurrentContext(old); return false; }
    auto& io=ImGui::GetIO();
    {
        PendingInput events[128];
        int count=0;
        {
            std::lock_guard<std::mutex> lock(pending_mutex);
            count=pending_count;
            if(count>0) std::memcpy(events,pending,sizeof(PendingInput)*count);
            pending_count=0;
        }
        for(int i=0;i<count;++i) {
            const auto& e=events[i];
            if(e.kind==0) {
                ImGuiKey key=map_virtual_key(e.value);
                if(key!=ImGuiKey_None) io.AddKeyEvent(key,e.down);
            } else if(e.kind==1) {
                io.AddInputCharacterUTF16((ImWchar16)e.value);
            } else if(e.kind==2) {
                io.AddMouseWheelEvent(0.f,e.amount);
            } else if(e.kind==3) {
                io.AddFocusEvent(e.down);
            }
        }
    }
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
    if (r.manager) stop=ui::menu(r,w,h);
    ImGui::Render();
    ImGui_ImplOpenGL3_RenderDrawData(ImGui::GetDrawData());
    ImGui::SetCurrentContext(old);
    return stop;
}





