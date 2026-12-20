#include "Modules.hpp"
#include "Esp.hpp"
namespace modules {
// Production registry. Add modules with explicit calls before seal().
void registerModules(Manager& manager) {
    esp::add(manager);
    manager.seal();
}
}
