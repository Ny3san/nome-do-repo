cmake_minimum_required(VERSION 3.20)
project(injector CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# MSVC x64 flags
if(MSVC)
    # Release: optimized
    set(CMAKE_CXX_FLAGS_RELEASE "${CMAKE_CXX_FLAGS_RELEASE} /O2 /Ob2 /GL /W4 /WX")
    # Debug: symbols + warnings
    set(CMAKE_CXX_FLAGS_DEBUG "${CMAKE_CXX_FLAGS_DEBUG} /Zi /Od /W4 /WX")
    # Subsystem: console para injector
    set(CMAKE_EXE_LINKER_FLAGS "${CMAKE_EXE_LINKER_FLAGS} /SUBSYSTEM:CONSOLE")
endif()

# Validar x64
if(NOT CMAKE_SIZEOF_VOID_P EQUAL 8)
    message(FATAL_ERROR "injector deve ser compilado para x64 (64-bit)")
endif()

# Output de compilação
message(STATUS "Buildando injector para x64")
message(STATUS "Configuration: ${CMAKE_BUILD_TYPE}")

# Executável principal (Fase 1 + Fase 2)
add_executable(injector.exe
    src/main.cpp
    src/process_finder.cpp
    src/dll_injector.cpp
)

target_include_directories(injector.exe PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/src
)

# Linkagem Windows
target_link_libraries(injector.exe
    kernel32.lib
    user32.lib
    advapi32.lib
    psapi.lib
)

# Definições de preprocessor
target_compile_definitions(injector.exe PRIVATE
    _WIN32_WINNT=0x0601
    UNICODE
    _UNICODE
)

# Properties
set_target_properties(injector.exe PROPERTIES
    OUTPUT_NAME "injector"
    SUFFIX ".exe"
)

# Target de testes
add_executable(process_finder_test
    src/process_finder.cpp
    ${CMAKE_SOURCE_DIR}/tests/process_finder_test.cpp
)

target_include_directories(process_finder_test PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/src
)

target_link_libraries(process_finder_test
    kernel32.lib
    user32.lib
    psapi.lib
)

target_compile_definitions(process_finder_test PRIVATE
    _WIN32_WINNT=0x0601
    UNICODE
    _UNICODE
)

set_target_properties(process_finder_test PROPERTIES
    OUTPUT_NAME "process_finder_test"
    SUFFIX ".exe"
)

# Target de testes - Fase 2
add_executable(dll_injector_test
    src/process_finder.cpp
    src/dll_injector.cpp
    ${CMAKE_SOURCE_DIR}/tests/dll_injector_test.cpp
)

target_include_directories(dll_injector_test PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/src
)

target_link_libraries(dll_injector_test
    kernel32.lib
    user32.lib
    psapi.lib
)

target_compile_definitions(dll_injector_test PRIVATE
    _WIN32_WINNT=0x0601
    UNICODE
    _UNICODE
)

set_target_properties(dll_injector_test PROPERTIES
    OUTPUT_NAME "dll_injector_test"
    SUFFIX ".exe"
)

# Instruções de build
message(STATUS "
========================================
Instruções de build:
========================================
mkdir build && cd build
cmake .. -G \"Visual Studio 17 2022\" -A x64
cmake --build . --config Release
# Ou Debug:
cmake --build . --config Debug

Executáveis:
  - Release/injector.exe
  - Release/process_finder_test.exe

========================================
")
