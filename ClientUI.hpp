#pragma once
// ClickGUI: custom-drawn layout following the reference screenshot (662 x 371
// design units, scaled uniformly to the game window). Everything is drawn
// with ImDrawList; gradients are applied per vertex so rounded shapes keep
// their corners. Only the search and profile-name boxes are real ImGui widgets.
#include "imgui.h"
#include "imgui_internal.h"
#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstdlib>
#include <string>
#include <unordered_map>
#include <vector>

namespace ui {
inline ImFont* regular=nullptr;
inline ImFont* bold=nullptr;
inline ImFont* semi=nullptr;

inline ImU32 C(unsigned hex,int a=255) { return IM_COL32((hex>>16)&255,(hex>>8)&255,hex&255,a); }
inline ImU32 mix(ImU32 a,ImU32 b,float t) {
    auto ch=[&](int sh){ return int(((a>>sh)&255)*(1-t)+((b>>sh)&255)*t+.5f); };
    return IM_COL32(ch(IM_COL32_R_SHIFT),ch(IM_COL32_G_SHIFT),ch(IM_COL32_B_SHIFT),ch(IM_COL32_A_SHIFT));
}
inline void loadFonts(ImGuiIO& io) {
    ImFontConfig cfg;
    cfg.OversampleH=3; cfg.OversampleV=2;
    regular=io.Fonts->AddFontFromFileTTF("C:\\Windows\\Fonts\\segoeui.ttf",18.f,&cfg);
    if(!regular) regular=io.Fonts->AddFontDefault();
    bold=io.Fonts->AddFontFromFileTTF("C:\\Windows\\Fonts\\segoeuib.ttf",18.f,&cfg);
    if(!bold) bold=regular;
    semi=io.Fonts->AddFontFromFileTTF("C:\\Windows\\Fonts\\seguisb.ttf",18.f,&cfg);
    if(!semi) semi=bold;
}

struct Ctx { ImDrawList* dl; ImVec2 o; float s; };
inline ImVec2 P(const Ctx& c,float x,float y) { return {c.o.x+x*c.s,c.o.y+y*c.s}; }
inline float stroke(const Ctx& c,float k=1) { return (std::max)(1.f,c.s*k); }

// Rounded rectangle with a vertical colour gradient and optional 1px border.
inline void card(const Ctx& c,float x,float y,float w,float h,float r,ImU32 top,ImU32 bot,ImU32 border=0) {
    auto a=P(c,x,y), b=P(c,x+w,y+h);
    int v0=c.dl->VtxBuffer.Size;
    c.dl->AddRectFilled(a,b,top,r*c.s);
    ImGui::ShadeVertsLinearColorGradientKeepAlpha(c.dl,v0,c.dl->VtxBuffer.Size,a,{a.x,b.y},top,bot);
    if(border) c.dl->AddRect(a,b,border,r*c.s,0,stroke(c,.7f));
}
// align: 0 left, 1 right, 2 centre. cy is the vertical centre of the text.
inline void text(const Ctx& c,ImFont* f,float size,float x,float cy,ImU32 col,const char* t,int align=0) {
    float fs=size*c.s;
    auto sz=f->CalcTextSizeA(fs,FLT_MAX,0,t);
    float px=c.o.x+x*c.s;
    if(align==1) px-=sz.x; else if(align==2) px-=sz.x*.5f;
    c.dl->AddText(f,fs,{px,c.o.y+cy*c.s-sz.y*.5f},col,t);
}
inline float width(const Ctx& c,ImFont* f,float size,const char* t) {
    return f->CalcTextSizeA(size*c.s,FLT_MAX,0,t).x/c.s;
}
inline void line(const Ctx& c,float x0,float y0,float x1,float y1,ImU32 col,float k=1) {
    c.dl->AddLine(P(c,x0,y0),P(c,x1,y1),col,stroke(c,k));
}
inline void circle(const Ctx& c,float x,float y,float r,ImU32 col,bool fill=false,float k=1) {
    if(fill) c.dl->AddCircleFilled(P(c,x,y),r*c.s,col,24);
    else c.dl->AddCircle(P(c,x,y),r*c.s,col,24,stroke(c,k));
}

// Thin-line glyphs on a 12 x 12 design-unit cell centred on (x,y).
enum Icon { Combat, Movement, Player, Render, Visual, Client, Configs, Friends, Settings, Search };
inline void iconRaw(const Ctx& c,int id,float x,float y,ImU32 col) {
    switch(id) {
    case Combat:   line(c,x-4,y-4,x+4,y+4,col); line(c,x+4,y-4,x-4,y+4,col);
                   line(c,x-5,y-1,x-1,y-5,col); line(c,x+5,y-1,x+1,y-5,col); break;
    case Movement: c.dl->AddRect(P(c,x-4,y-1),P(c,x-1,y+4),col,1.5f*c.s,0,stroke(c));
                   c.dl->AddRect(P(c,x+1,y-4),P(c,x+4,y+1),col,1.5f*c.s,0,stroke(c)); break;
    case Player:   circle(c,x,y-2.6f,2.3f,col);
                   c.dl->PathArcTo(P(c,x,y+5.6f),5.f*c.s,IM_PI*1.15f,IM_PI*1.85f,12);
                   c.dl->PathStroke(col,0,stroke(c)); break;
    case Render:   c.dl->AddRect(P(c,x-5,y-4),P(c,x+5,y+2),col,1.5f*c.s,0,stroke(c));
                   line(c,x,y+2,x,y+5,col); line(c,x-3,y+5,x+3,y+5,col); break;
    case Visual:   line(c,x,y-5,x,y+5,col); line(c,x-5,y,x+5,y,col);
                   line(c,x-2.5f,y-2.5f,x+2.5f,y+2.5f,col,.7f); line(c,x+2.5f,y-2.5f,x-2.5f,y+2.5f,col,.7f); break;
    case Client: { ImVec2 pts[6]; for(int i=0;i<6;++i) { float a=IM_PI/3*i-IM_PI/2; pts[i]=P(c,x+std::cos(a)*5.2f,y+std::sin(a)*5.2f); }
                   c.dl->AddPolyline(pts,6,col,ImDrawFlags_Closed,stroke(c));
                   line(c,x,y,x,y+5.2f,col,.7f); line(c,x,y,x+4.5f,y-2.6f,col,.7f); line(c,x,y,x-4.5f,y-2.6f,col,.7f); break; }
    case Configs:  line(c,x-5,y+3,x+5,y+3,col);
                   c.dl->PathArcTo(P(c,x-2.5f,y+0.2f),2.8f*c.s,IM_PI*.5f,IM_PI*1.5f,10); c.dl->PathStroke(col,0,stroke(c));
                   c.dl->PathArcTo(P(c,x+1.2f,y-0.8f),3.8f*c.s,IM_PI,IM_PI*2.2f,12); c.dl->PathStroke(col,0,stroke(c));
                   c.dl->PathArcTo(P(c,x+3.6f,y+0.2f),2.8f*c.s,IM_PI*1.5f,IM_PI*2.5f,10); c.dl->PathStroke(col,0,stroke(c)); break;
    case Friends:  circle(c,x-2,y-2.6f,2.2f,col); circle(c,x+3,y-1.6f,1.8f,col);
                   c.dl->PathArcTo(P(c,x-2,y+5.5f),4.f*c.s,IM_PI*1.15f,IM_PI*1.85f,10); c.dl->PathStroke(col,0,stroke(c));
                   c.dl->PathArcTo(P(c,x+3,y+4.6f),3.2f*c.s,IM_PI*1.2f,IM_PI*1.8f,8); c.dl->PathStroke(col,0,stroke(c)); break;
    case Settings: for(int i=0;i<3;++i) { float px=x-4+i*4; line(c,px,y-5,px,y+5,col); circle(c,px,y+(i==1?-1.5f:1.5f),1.4f,col,true); } break;
    case Search:   circle(c,x-1,y-1,3.4f,col); line(c,x+1.5f,y+1.5f,x+4.5f,y+4.5f,col); break;
    }
}

// Icons are authored on a 12-unit cell; draw them 1.2x for the 1006-wide layout.
inline void icon(const Ctx& c,int id,float x,float y,ImU32 col) {
    Ctx ic{c.dl,P(c,x,y),c.s*1.2f};
    iconRaw(ic,id,0,0,col);
}
inline bool inside(const ImVec2& m,const ImVec2& a,const ImVec2& b) { return m.x>=a.x && m.x<b.x && m.y>=a.y && m.y<b.y; }
inline float animate(const std::string& key,float target,float dt) {
    static std::unordered_map<std::string,float> values;
    auto& v=values.try_emplace(key,target).first->second;
    v+=(target-v)*(std::min)(1.f,dt*16.f);
    return v;
}
inline bool contains(std::string hay,std::string needle) {
    auto low=[](std::string& s){ for(auto& ch:s) ch=(char)std::tolower((unsigned char)ch); };
    low(hay); low(needle);
    return hay.find(needle)!=std::string::npos;
}
// Visual preview only (LOCALCLIENT_UI_DEMO=1): placeholder rows for checking the layout.
inline bool demo() { static const bool on=std::getenv("LOCALCLIENT_UI_DEMO")!=nullptr; return on; }
}
