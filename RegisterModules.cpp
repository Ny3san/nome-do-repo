#include "Modules.hpp"
namespace modules {
// Production registry: intentionally empty. Add modules with explicit calls,
// for example:  manager.add(spec, create<MyModule>);  before seal().
void registerModules(Manager& manager) {
    manager.seal();
}
}
