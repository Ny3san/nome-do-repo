#pragma once
#include "ClientUI.hpp"

// Layout is authored in design units of the 1006 x 588 reference image.
namespace ui {
struct Item {
    std::string id,name,desc,group;
    int category=0;
    bool on=false,pending=false,locked=false,demoItem=false;
};
inline const char* kCategories[6]={"Combat","Movement","Player","Render","Visual","Client"};
inline const char* kSettings[3]={"Configs","Friends","Settings"};

inline int vsyncInterval() {
    typedef int(WINAPI* Get)(void);
    static Get get=(Get)wglGetProcAddress("wglGetSwapIntervalEXT");
    return get?get():-1;
}
inline std::vector<Item>& demoItems() {
    static std::vector<Item> items=[]{
        std::vector<Item> v;
        for(int i=0;i<8;++i)
            v.push_back({"demoC"+std::to_string(i),"Placeholder module "+std::to_string(i+1),
                         "One-line description of what this placeholder option would do.",
                         i<4?"Group A":"Group B",0,false,false,false,true});
        for(int i=1;i<6;++i)
            v.push_back({"demoX"+std::to_string(i),"Placeholder module "+std::to_string(i+10),
                         "One-line description of what this placeholder option would do.","",i,false,false,false,true});
        return v;
    }();
    return items;
}
inline std::vector<Item> collect(Runtime& r) {
    std::vector<Item> out;
    if(r.manager) for(auto& row:r.rows) {
        auto& spec=r.manager->spec(row.id);
        Item it;
        it.id=row.id; it.name=spec.name; it.desc=row.status.error.empty()?spec.description:row.status.error;
        it.group=spec.group; it.category=(int)spec.category;
        it.on=row.status.requested;
        it.pending=row.status.state==modules::State::Enabling || row.status.state==modules::State::Disabling;
        it.locked=spec.required && !r.local;
        out.push_back(std::move(it));
    }
    if(out.empty() && demo()) out=demoItems();
    return out;
}
inline ImU32 fade(ImU32 col,float alpha) {
    return (col&0x00ffffff)|((ImU32)(((col>>24)&255)*alpha+.5f)<<24);
}
inline void toggle(const Ctx& c,const std::string& id,float xr,float cy,bool on,float dt,float alpha) {
    float t=animate("tg"+id,on?1.f:0.f,dt);
    auto track=mix(C(0x51565a),C(0xdcdddf),t);
    auto knob=mix(C(0x9ea0a3),C(0x1e2022),t);
    card(c,xr-24,cy-6,24,12,6,fade(track,alpha),fade(track,alpha));
    circle(c,xr-24+8+t*8.f,cy,5.f,fade(knob,alpha),true);
}
inline bool pill(const Ctx& c,const ImVec2& m,bool click,float xr,float cy,float w,const char* label) {
    ImVec2 a=P(c,xr-w,cy-11),b=P(c,xr,cy+11);
    bool hover=inside(m,a,b);
    if(click) fprintf(stderr,"[ui] pill '%s' click m=(%.0f,%.0f) box=(%.0f,%.0f)-(%.0f,%.0f) hover=%d\n",label,m.x,m.y,a.x,a.y,b.x,b.y,(int)hover);
    card(c,xr-w,cy-11,w,22,11,hover?C(0x46494c):C(0x3a3c3f),hover?C(0x3a3c3f):C(0x303234),C(0x4b4e51));
    text(c,semi,11.5f,xr-w*.5f,cy,C(0xe6e7e8),label,2);
    return hover && click;
}
// Row card used by every page. Returns true when clicked.
inline bool row(const Ctx& c,const ImVec2& m,bool click,bool interactive,float y,const char* title,const char* desc,float dt,const std::string& key,float alpha=1) {
    ImVec2 a=P(c,259,y),b=P(c,979,y+54);
    bool hover=interactive && inside(m,a,b);
    float h=animate("rw"+key,hover?1.f:0.f,dt);
    card(c,259,y,720,54,9,fade(mix(C(0x33353a),C(0x3b3d41),h),alpha),fade(mix(C(0x2c2e31),C(0x34363a),h),alpha),fade(C(0x3a3c40),alpha));
    text(c,semi,15.6f,274,y+18.5f,fade(C(0xeeeeef),alpha),title);
    text(c,regular,12.4f,274,y+35.f,fade(C(0x75787b),alpha),desc);
    return hover && click;
}
inline void emptyState(const Ctx& c,const char* a,const char* b) {
    text(c,semi,16.f,618,300,C(0x7a7d80),a,2);
    text(c,regular,12.f,618,320,C(0x585b5e),b,2);
}
inline void input(const Ctx& c,const char* id,char* buf,size_t n,const char* hint,float x,float cy,float w,float size,float height) {
    float base=ImGui::GetFont()->FontSize;
    ImGui::SetWindowFontScale(size*c.s/base);
    float pad=(std::max)(0.f,(height*c.s-ImGui::GetFontSize())*.5f);
    ImGui::PushStyleVar(ImGuiStyleVar_FramePadding,{0,pad});
    ImGui::PushStyleVar(ImGuiStyleVar_FrameBorderSize,0);
    ImGui::PushStyleColor(ImGuiCol_FrameBg,0);
    ImGui::PushStyleColor(ImGuiCol_Text,C(0xeceded));
    ImGui::PushStyleColor(ImGuiCol_TextDisabled,C(0x66696c));
    ImGui::SetCursorScreenPos(P(c,x,cy-height*.5f));
    ImGui::SetNextItemWidth(w*c.s);
    ImGui::InputTextWithHint(id,hint,buf,n);
    ImGui::PopStyleColor(3);
    ImGui::PopStyleVar(2);
    ImGui::SetWindowFontScale(1.f);
}
// Faint drifting specks in the window background (visible in the reference).
inline void specks(const Ctx& c,float t) {
    for(int i=0;i<44;++i) {
        unsigned h=(unsigned)i*2654435761u;
        float fx=(h&1023)/1023.f, fy=((h>>10)&1023)/1023.f;
        float spd=2.f+((h>>20)&7);
        float x=8+fx*990, y=std::fmod(8+fy*572-t*spd*.6f+572*4,572.f)+8;
        int a=14+(int)((h>>23)&31);
        circle(c,x,y,.8f+((h>>28)&3)*.3f,C(0xffffff,a),true);
    }
}

// Returns true when "Stop runtime" is pressed.
inline bool menu(Runtime& r,int w,int h) {
    static int page=0;
    static char search[48]="";
    static float scroll=0;
    auto& io=ImGui::GetIO();
    float dt=io.DeltaTime;
    float W=(std::min)(w*.9f,h*.9f*1006.f/588.f), s=W/1006.f, H=588.f*s;
    ImVec2 o{std::floor((w-W)*.5f),std::floor((h-H)*.5f)};
    ImGui::SetNextWindowPos({0,0});
    ImGui::SetNextWindowSize({(float)w,(float)h});
    ImGui::Begin("##client",nullptr,ImGuiWindowFlags_NoDecoration|ImGuiWindowFlags_NoBackground|
                 ImGuiWindowFlags_NoSavedSettings|ImGuiWindowFlags_NoBringToFrontOnFocus|ImGuiWindowFlags_NoNav|
                 ImGuiWindowFlags_NoScrollWithMouse);
    Ctx c{ImGui::GetWindowDrawList(),o,s};
    auto* dl=c.dl;
    const ImVec2 m=io.MousePos;
    const bool click=ImGui::IsMouseClicked(0);
    static float clock=0; clock+=dt;
    bool stop=false;

    dl->AddRectFilled({0,0},{(float)w,(float)h},C(0x000000,130));
    for(int i=3;i>=1;--i) dl->AddRectFilled(P(c,-i*3.f,-i*3.f+4),P(c,1006+i*3.f,588+i*3.f+4),C(0x000000,14),(14+i*3)*s);
    card(c,0,0,1006,588,15,C(0x15181a),C(0x0b0d0e),C(0x2a2d2f));
    card(c,8,8,990,572,12,C(0x24282b),C(0x0e1011),C(0x2b2e31));
    specks(c,clock);

    // ---- top bar
    card(c,18,28,968,40,10,C(0x232526),C(0x17191a),C(0x303335));
    {   // brand mark: two slanted strokes (original artwork)
        ImVec2 a=P(c,35,61),b=P(c,43,36),d=P(c,46,36),e=P(c,39,61);
        dl->AddQuadFilled(P(c,36,58),P(c,44,37),P(c,47.5f,37),P(c,40,58),C(0xf2f2f2)); (void)a;(void)b;(void)d;(void)e;
        dl->AddQuadFilled(P(c,44,58),P(c,52,37),P(c,55.5f,37),P(c,48,58),C(0xf2f2f2));
        line(c,41,53,50,53,C(0xf2f2f2),2.2f);
    }
    text(c,semi,16.f,63,48.5f,C(0xf0f0f0),"Dir Client");
    int active=0;
    for(auto& row:r.rows) if(row.status.state==modules::State::Enabled) ++active;
    {
        std::string a=std::to_string(active)+" ACTIVE";
        float tw=width(c,regular,13.f,a.c_str());
        float x0=503-(tw+13)*.5f;
        circle(c,x0+2,48.5f,2.4f,C(0xe9eaeb),true);
        text(c,regular,13.f,x0+13,48.5f,C(0xb9bbbd),a.c_str());
    }
    {
        int vs=vsyncInterval();
        std::string fps="FPS: "+std::to_string(r.fps);
        std::string v=std::string("VSync: ")+(vs<0?"n/a":vs?"On":"Off");
        float vw=width(c,regular,13.f,v.c_str());
        text(c,regular,13.f,967,48.5f,C(0x8b8e91),v.c_str(),1);
        text(c,regular,13.f,967-vw-9,48.5f,C(0x5f6265),".",1);
        float fw=width(c,regular,9.5f,fps.c_str());
        text(c,regular,13.f,967-vw-24,48.5f,C(0x8b8e91),fps.c_str(),1);
        (void)fw;
    }

    // ---- sidebar
    card(c,18,79,222,487,12,C(0x26282b),C(0x16181a),C(0x2c2f31));
    std::vector<Item> items=collect(r);
    auto navItem=[&](int idx,float cy,const char* label,int iconId) {
        ImVec2 a=P(c,25,cy-16.5f),b=P(c,233,cy+16.5f);
        bool hover=inside(m,a,b), sel=page==idx;
        float hv=animate("nav"+std::to_string(idx),hover?1.f:0.f,dt);
        if(sel) card(c,25,cy-16.5f,208,33,16.5f,C(0x3a3c3f),C(0x2d2f31),C(0x47494c));
        else if(hv>.01f) card(c,25,cy-16.5f,208,33,16.5f,C(0x2b2d2f,int(hv*200)),C(0x2b2d2f,int(hv*200)));
        auto col=sel?C(0xf2f2f2):mix(C(0x8d8f92),C(0xc8c9ca),hv);
        icon(c,iconId,45,cy,col);
        text(c,semi,14.8f,65,cy,col,label);
        if(hover && click && page!=idx) { page=idx; search[0]=0; scroll=0; }
        return sel;
    };
    text(c,regular,11.8f,30,93.5f,C(0x5d6063),"Client categories");
    for(int i=0;i<6;++i) {
        float cy=124.5f+i*37.7f;
        if(navItem(i,cy,kCategories[i],i)) {
            int n=0; for(auto& it:items) if(it.category==i) ++n;
            circle(c,214,cy,8.8f,C(0xf1f1f1),true);
            auto num=std::to_string(n);
            text(c,bold,10.5f,214,cy,C(0x1a1c1d),num.c_str(),2);
        }
    }
    line(c,30,341,230,341,C(0x2d3033),.8f);
    text(c,regular,11.8f,30,354.5f,C(0x5d6063),"Settings");
    const float sy[3]={382,416.5f,451};
    for(int i=0;i<3;++i) navItem(6+i,sy[i],kSettings[i],Configs+i);
    // profile card
    card(c,29,503,201,53,12,C(0x25282a),C(0x1b1d1f),C(0x303335));
    {
        int v0=dl->VtxBuffer.Size;
        dl->AddCircleFilled(P(c,55,529.5f),16.5f*s,C(0x4f7fae),32);
        ImGui::ShadeVertsLinearColorGradientKeepAlpha(dl,v0,dl->VtxBuffer.Size,P(c,55,513),P(c,55,546),C(0x3f6a94),C(0xb9b45c));
        dl->AddCircle(P(c,55,529.5f),16.5f*s,C(0x000000,70),32,stroke(c,.8f));
    }
    text(c,semi,14.f,82,523,C(0xeeeeee),panel.active.c_str());
    text(c,regular,10.8f,82,538.5f,C(0x686b6e),"LOCAL PROFILE");
    circle(c,217,518,2.4f,C(0xececec),true);

    // ---- main panel
    card(c,250,79,737,487,12,C(0x27292c),C(0x17191b),C(0x2c2f31));
    const bool categoryPage=page<6;
    std::vector<const Item*> shown;
    if(categoryPage) {
        for(auto& it:items) if(it.category==page && (!search[0] || contains(it.name,search) || contains(it.desc,search))) shown.push_back(&it);
        card(c,264,91,709,32,16,C(0x353839),C(0x303334),C(0x3f4244));
        icon(c,Search,282,107.5f,C(0x8d9093));
        std::string hint=std::string("Search ")+kCategories[page]+" modules...";
        input(c,"##search",search,sizeof search,hint.c_str(),300,107.5f,600,15.f,32);
        int total=0; for(auto& it:items) if(it.category==page) ++total;
        auto num=std::to_string(total);
        circle(c,954,107.5f,10,C(0x424547),false,.8f);
        text(c,regular,10.5f,954,107.5f,C(0x8d9093),num.c_str(),2);
    }
    ImVec2 clipA=P(c,251,134),clipB=P(c,986,561);
    dl->PushClipRect(clipA,clipB,true);
    const bool listHot=inside(m,clipA,clipB);
    if(click) fprintf(stderr,"[ui] click m=(%.0f,%.0f) page=%d listHot=%d clip=(%.0f,%.0f)-(%.0f,%.0f) win=%dx%d\n",m.x,m.y,page,(int)listHot,clipA.x,clipA.y,clipB.x,clipB.y,w,h);
    float y=147+scroll, content=0;
    auto heading=[&](const char* label,float yy) {
        text(c,regular,11.6f,263,yy+1,C(0x7d8083),label);
        line(c,263,yy+13,975,yy+13,C(0x35383b),.8f);
    };
    if(categoryPage) {
        if(shown.empty()) {
            if(items.empty()) emptyState(c,"No modules registered","Add modules in RegisterModules.cpp");
            else emptyState(c,"No results","Nothing matches your search");
        }
        std::string group="\x01";
        for(auto* it:shown) {
            if(it->group!=group) {
                group=it->group;
                if(!group.empty()) { heading(group.c_str(),y+1); y+=20; }
            }
            float alpha=it->locked?.45f:1.f;
            bool hit=row(c,m,click,listHot && !it->locked,y,it->name.c_str(),it->desc.c_str(),dt,it->id,alpha);
            toggle(c,it->id,967,y+27,it->on,dt,alpha);
            if(hit) {
                if(it->demoItem) { for(auto& d:demoItems()) if(d.id==it->id) d.on=!d.on; }
                else if(r.manager->request(it->id,!it->on)) panel.change();
            }
            y+=62;
        }
    } else if(page==6) {
        heading("Profiles",148+scroll);
        y=167+scroll;
        row(c,m,click,false,y,"Profile name",panel.message.c_str(),dt,"cfg0");
        card(c,790,y+13,170,28,14,C(0x26282a),C(0x202224),C(0x3c3f42));
        input(c,"##profile",panel.name,sizeof panel.name,"profile id",804,y+27,148,13.f,28);
        y+=62;
        row(c,m,click,false,y,"Save profile","Write the current settings to the profile above",dt,"cfg1");
        if(pill(c,m,click&&listHot,967,y+27,70,"Save")) panel.select(r,true);
        y+=62;
        row(c,m,click,false,y,"Load profile","Replace the current settings with the saved profile",dt,"cfg2");
        if(pill(c,m,click&&listHot,967,y+27,70,"Load")) panel.select(r,false);
        y+=62;
    } else if(page==7) {
        emptyState(c,"Nothing here yet","Friends are not available in this build");
    } else {
        heading("Runtime",148+scroll);
        y=167+scroll;
        std::string info=std::string("Minecraft 1.21.11  |  ABI 4  |  ")+(r.local?"Private world":"Read only");
        row(c,m,click,false,y,"Status",info.c_str(),dt,"st0");
        y+=62;
        row(c,m,click,false,y,"Menu key","Right Shift opens and closes this menu",dt,"st1");
        y+=62;
        row(c,m,click,false,y,"Stop runtime","Disables modules and restores game state. The DLL stays loaded until Minecraft exits.",dt,"st2");
        if(pill(c,m,click&&listHot,967,y+27,70,"Stop")) stop=true;
        y+=62;
    }
    content=(y-scroll)-134;
    dl->PopClipRect();
    float visible=561-134.f;
    float minScroll=(std::min)(0.f,visible-content);
    if(listHot && io.MouseWheel!=0) scroll+=io.MouseWheel*50.f;
    scroll=(std::max)(minScroll,(std::min)(0.f,scroll));
    if(content>visible) {   // thin scrollbar
        float th=visible*visible/content, ty=134+(-scroll/(content-visible))*(visible-th);
        dl->AddRectFilled(P(c,980,ty),P(c,984,ty+th),C(0x8b8e90,170),2*s);
    }
    ImGui::End();
    return stop;
}
}
