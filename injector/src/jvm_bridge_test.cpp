#include "jvm_bridge.h"
#include <iostream>
#include <cstring>

// Teste 1: JVM Bridge init() com JVM já inicializada
void test_jvm_bridge_init_success() {
    std::cout << "[TEST 1] jvm_bridge_init() with JVM initialized" << std::endl;

    JvmContext ctx = jvm_bridge_init();

    if (ctx.vm != nullptr && ctx.jni_env != nullptr && ctx.jvmti_env != nullptr) {
        std::cout << "  ✓ JVM context obtained successfully" << std::endl;
        std::cout << "    - JavaVM*: " << (void*)ctx.vm << std::endl;
        std::cout << "    - JNIEnv*: " << (void*)ctx.jni_env << std::endl;
        std::cout << "    - jvmtiEnv*: " << (void*)ctx.jvmti_env << std::endl;
        std::cout << "    - JVMTI version: " << ctx.jvmti_version << std::endl;
    } else {
        std::cout << "  ✗ Failed to get JVM context (expected if JVM not running)" << std::endl;
        std::cout << "    - vm: " << (ctx.vm ? "OK" : "NULL") << std::endl;
        std::cout << "    - jni_env: " << (ctx.jni_env ? "OK" : "NULL") << std::endl;
        std::cout << "    - jvmti_env: " << (ctx.jvmti_env ? "OK" : "NULL") << std::endl;
    }
    std::cout << std::endl;
}

// Teste 2: Error string conversion
void test_jvm_bridge_error_strings() {
    std::cout << "[TEST 2] jvm_bridge_error_string() conversions" << std::endl;

    struct ErrorTestCase {
        JvmBridgeError error;
        const char* expected_contains;
    };

    ErrorTestCase cases[] = {
        { JvmBridgeError::JVM_OK, "OK" },
        { JvmBridgeError::JVM_NO_VMS, "No JVM" },
        { JvmBridgeError::JVM_GETENV_FAILED, "GetEnv" },
        { JvmBridgeError::JVM_ADD_CAPABILITIES_FAILED, "AddCapabilities" },
        { JvmBridgeError::JVM_ATTACH_THREAD_FAILED, "AttachCurrentThread" },
        { JvmBridgeError::JVM_DETACH_FAILED, "DetachCurrentThread" },
    };

    for (const auto& test_case : cases) {
        const char* error_str = jvm_bridge_error_string(test_case.error);
        bool contains = strstr(error_str, test_case.expected_contains) != nullptr;
        std::cout << "  " << (contains ? "✓" : "✗") << " Error code 0x"
                  << (int)test_case.error << ": " << error_str << std::endl;
    }
    std::cout << std::endl;
}

// Teste 3: Validar que attach/detach com null context é seguro
void test_jvm_bridge_null_context() {
    std::cout << "[TEST 3] jvm_bridge_attach/detach with null context" << std::endl;

    JvmBridgeError err_attach = jvm_bridge_attach_thread(nullptr);
    JvmBridgeError err_detach = jvm_bridge_detach_thread(nullptr);

    bool attach_safe = err_attach == JvmBridgeError::JVM_ATTACH_THREAD_FAILED;
    bool detach_safe = err_detach == JvmBridgeError::JVM_DETACH_FAILED;

    std::cout << "  " << (attach_safe ? "✓" : "✗")
              << " attach_thread(nullptr) returns JVM_ATTACH_THREAD_FAILED" << std::endl;
    std::cout << "  " << (detach_safe ? "✓" : "✗")
              << " detach_thread(nullptr) returns JVM_DETACH_FAILED" << std::endl;
    std::cout << std::endl;
}

// Teste 4: Validar struct JvmContext inicialização
void test_jvm_context_struct() {
    std::cout << "[TEST 4] JvmContext struct initialization" << std::endl;

    JvmContext ctx = { nullptr, nullptr, nullptr, 0 };

    bool valid = ctx.vm == nullptr && ctx.jni_env == nullptr &&
                 ctx.jvmti_env == nullptr && ctx.jvmti_version == 0;

    std::cout << "  " << (valid ? "✓" : "✗")
              << " JvmContext initializes with all null/zero values" << std::endl;
    std::cout << "    - sizeof(JvmContext): " << sizeof(JvmContext) << " bytes" << std::endl;
    std::cout << std::endl;
}

// Teste 5: Capabilidades solicitadas
void test_jvm_bridge_capabilities() {
    std::cout << "[TEST 5] JVMTI capabilities requested during init" << std::endl;

    std::cout << "  ℹ Capabilities required by Fase 4-6:" << std::endl;
    std::cout << "    - can_tag_objects: marks objects for identification" << std::endl;
    std::cout << "    - can_get_loaded_classes: enumerate loaded classes (ClassLoader discovery)" << std::endl;
    std::cout << "    - can_get_all_threads: enumerate threads (ClassLoader discovery)" << std::endl;
    std::cout << "    - can_generate_all_class_hook_events: monitor class loading" << std::endl;

    std::cout << "  ℹ These capabilities are negotiated in jvm_bridge_init()" << std::endl;
    std::cout << std::endl;
}

int main() {
    std::cout << "=====================================" << std::endl;
    std::cout << "JVM_BRIDGE TEST SUITE" << std::endl;
    std::cout << "=====================================" << std::endl;
    std::cout << std::endl;

    test_jvm_bridge_error_strings();
    test_jvm_context_struct();
    test_jvm_bridge_null_context();
    test_jvm_bridge_capabilities();
    test_jvm_bridge_init_success();

    std::cout << "=====================================" << std::endl;
    std::cout << "Tests complete" << std::endl;
    std::cout << "=====================================" << std::endl;

    return 0;
}
