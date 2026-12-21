cmake_minimum_required(VERSION 3.24)
project(Client LANGUAGES CXX)
set(CMAKE_CXX_STANDARD 17)
if(NOT WIN32 OR NOT CMAKE_SIZEOF_VOID_P EQUAL 8)
  message(FATAL_ERROR "Windows x64 required")
endif()
find_package(JNI REQUIRED)

set(IMGUI_DIR ${CMAKE_SOURCE_DIR}/third_party/imgui-1.91.9b)

add_library(client_core STATIC modules/Modules.cpp modules/RegisterModules.cpp)
target_include_directories(client_core PUBLIC modules config ui)

add_library(client_bridge OBJECT native-agent/src/dllmain.cpp native-agent/src/fabric_inject.cpp)
target_include_directories(client_bridge PRIVATE native-agent/src)
target_link_libraries(client_bridge PRIVATE JNI::JNI client_core)

add_library(client_render STATIC native-agent/src/render.cpp
  ${IMGUI_DIR}/imgui.cpp ${IMGUI_DIR}/imgui_draw.cpp
  ${IMGUI_DIR}/imgui_widgets.cpp ${IMGUI_DIR}/imgui_tables.cpp
  ${IMGUI_DIR}/backends/imgui_impl_opengl3.cpp)
target_include_directories(client_render PRIVATE ${IMGUI_DIR} ui config modules native-agent/src)
target_link_libraries(client_render PUBLIC client_core opengl32 comdlg32 windowscodecs ole32 uuid)

add_library(client_native SHARED $<TARGET_OBJECTS:client_bridge>)
set_target_properties(client_native PROPERTIES PREFIX "" OUTPUT_NAME client-native)
target_link_libraries(client_native PRIVATE client_render client_core)

add_subdirectory(injector)
add_subdirectory(loader)

enable_testing()
add_executable(core_tests tests/tests.cpp)
target_link_libraries(core_tests PRIVATE client_core)
add_test(NAME module_lifecycle COMMAND core_tests)

add_executable(render_fixture ui/render_test.cpp)
target_include_directories(render_fixture PRIVATE ui config modules native-agent/src)
target_link_libraries(render_fixture PRIVATE client_render)
add_test(NAME hidden_frame COMMAND render_fixture)
