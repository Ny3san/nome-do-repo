set(IMGUI_DIR ${CMAKE_SOURCE_DIR}/third_party/imgui-1.91.9b)

add_executable(dir-loader WIN32
  src/main.cpp
  ${IMGUI_DIR}/imgui.cpp
  ${IMGUI_DIR}/imgui_draw.cpp
  ${IMGUI_DIR}/imgui_widgets.cpp
  ${IMGUI_DIR}/imgui_tables.cpp
  ${IMGUI_DIR}/backends/imgui_impl_win32.cpp
  ${IMGUI_DIR}/backends/imgui_impl_dx11.cpp
)

target_include_directories(dir-loader PRIVATE
  ${IMGUI_DIR}
  ${IMGUI_DIR}/backends
)

target_link_libraries(dir-loader PRIVATE d3d11 dxgi dwmapi d3dcompiler)

# Ship a self-contained loader. Without these flags clang links libc++ and
# libunwind as DLLs, which makes the executable fail on machines that do not
# have the LLVM toolchain installed.
target_link_options(dir-loader PRIVATE -static -static-libgcc -static-libstdc++ -lc++ -lc++abi -lunwind)
