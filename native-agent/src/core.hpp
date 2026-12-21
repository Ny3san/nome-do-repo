#pragma once
#include "Modules.hpp"
#include <chrono>
#include <deque>
#include <vector>
#include <string>
#include <algorithm>

struct Runtime {
    using Clock=std::chrono::steady_clock;
    struct Notice { std::string text; Clock::time_point until; };
    struct Row { std::string id,label,detail; modules::Summary status{}; };
    std::vector<Row> rows;
    bool world=false, local=false;
    int fps=0;
    unsigned long long ticks=0;
    modules::Manager* manager=nullptr;
    modules::Output output;
    Clock::time_point sampled;
    std::deque<Notice> notices;
    void notify(std::string text) {
        auto now=Clock::now();
        for (auto& n:notices) if (n.text==text && n.until>now) return;
        if (notices.size()>=8) notices.pop_front();
        notices.push_back({std::move(text),now+std::chrono::seconds(4)});
    }
    int tick(bool loaded,int current,modules::Tick generation=0,bool focused=true,
             bool paused=false,bool screen=false,unsigned flags=0) {
        world=loaded;
        local=world && (flags&1);
        fps=current;
        sampled=Clock::now();
        ++ticks;
        if (!manager) return 0;
        // Test registries may contain only probes.
        if (flags&4 && manager->contains("light")) {
            manager->request("light",false);
            notify("Brightness released: manual change or rejection");
        }
        manager->tick({ticks,generation,world,fps,local?(flags&3):0,focused,paused,screen});
        output=manager->output;
        if (rows.size()!=manager->ids().size()) {
            rows.clear();
            for (auto& id:manager->ids()) {
                auto& spec=manager->spec(id);
                rows.push_back({id,spec.name,spec.description,{}});
            }
        }
        for (auto& row:rows) {
            auto next=manager->summary(row.id);
            if (next.error!=row.status.error && !next.error.empty())
                notify(row.label+": "+next.error);
            else if (next.state!=row.status.state)
                notify(row.label+(next.state==modules::State::Enabled?" on":" off"));
            row.status=std::move(next);
        }
        return (output.gamma+1) | (output.sprint?256:0);
    }
};
bool draw(Runtime&,int,int,double,double,bool,bool);
bool ui_ready();
void cleanup();
void sendInput(int);
void queueKey(int vk, bool down);
void queueChar(unsigned int ch);
void queueWheel(float dy);
void queueFocus(bool focused);
void clearInputQueue();
void profileTick(Runtime&,bool);
