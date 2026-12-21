#include "core.hpp"
int main() {
    Runtime r;
    bool stop=draw(r,800,600,0,0,false,false);
    cleanup();
    return stop;
}
