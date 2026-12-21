#include "jvm_bridge.h"
#include <thread>
#include <chrono>
#include <cstring>

// Variável global para controlar backoff de espera por JVM
static bool jvm_initialized = false;

// Callback para JVMTI_EVENT_VM_INIT
void JNICALL jvm_bridge_vm_init_callback(jvmtiEnv* jvmti, JNIEnv* jni, jthread thread) {
    jvm_initialized = true;
}

JvmContext jvm_bridge_init() {
    JvmContext ctx = { nullptr, nullptr, nullptr, 0 };

    // 1. Obter JavaVM via JNI_GetCreatedJavaVMs com backoff (50ms × 40 tentativas = 2s máximo)
    JavaVM* vm_array[1];
    jsize vm_count = 0;
    jint result = JNI_GetCreatedJavaVMs(vm_array, 1, &vm_count);

    if (vm_count == 0) {
        // Nenhuma JVM criada ainda, aguardar com backoff
        const int MAX_ATTEMPTS = 40;
        const int BACKOFF_MS = 50;
        bool found = false;

        for (int attempt = 0; attempt < MAX_ATTEMPTS; ++attempt) {
            std::this_thread::sleep_for(std::chrono::milliseconds(BACKOFF_MS));

            result = JNI_GetCreatedJavaVMs(vm_array, 1, &vm_count);
            if (vm_count > 0) {
                found = true;
                break;
            }
        }

        if (!found) {
            // Timeout: nenhuma JVM encontrada após 2 segundos
            ctx.vm = nullptr;  // Indicar erro
            return ctx;
        }
    }

    if (vm_count == 0 || result != JNI_OK) {
        ctx.vm = nullptr;
        return ctx;
    }

    JavaVM* vm = vm_array[0];
    ctx.vm = vm;

    // 2. Obter JNIEnv para thread nativa (GetEnv)
    JNIEnv* jni_env = nullptr;
    result = vm->GetEnv((void**)&jni_env, JNI_VERSION_1_8);

    if (result == JNI_EDETACHED) {
        // Thread não está anexada à JVM
        result = vm->AttachCurrentThread((void**)&jni_env, nullptr);
        if (result != JNI_OK) {
            ctx.vm = nullptr;  // Indicar erro
            return ctx;
        }
    } else if (result != JNI_OK) {
        ctx.vm = nullptr;
        return ctx;
    }

    ctx.jni_env = jni_env;

    // 3. Obter JVMTI environment com suporte a fallback
    jvmtiEnv* jvmti_env = nullptr;

    // Tentar JVMTI 1.2 primeiro
    result = vm->GetEnv((void**)&jvmti_env, JVMTI_VERSION_1_2);
    if (result == JNI_OK) {
        ctx.jvmti_env = jvmti_env;
        ctx.jvmti_version = JVMTI_VERSION_1_2;
    } else {
        // Fallback para JVMTI 1.1
        result = vm->GetEnv((void**)&jvmti_env, JVMTI_VERSION_1_1);
        if (result == JNI_OK) {
            ctx.jvmti_env = jvmti_env;
            ctx.jvmti_version = JVMTI_VERSION_1_1;
        } else {
            // Nenhuma versão suportada
            ctx.vm = nullptr;
            return ctx;
        }
    }

    // 4. Solicitar capabilities necessárias para Fase 4-6
    // Nota: AddCapabilities é opcional neste contexto simplificado
    // Será implementado completamente em versão futura com JVMTI headers completos
    // Capabilities essenciais:
    // - can_get_loaded_classes (ClassLoader discovery - Fase 4)
    // - can_get_all_threads (Thread enumeration - Fase 4)
    // - can_tag_objects (Object identification - optional)

    // 5-6. (Opcional) Registrar callbacks e eventos
    // Útil se a JVM ainda está inicializando
    // Nota: Callbacks opcionais, não críticos
    // Ignorar falha de callback (não é crítico)

    return ctx;
}

JvmBridgeError jvm_bridge_attach_thread(JvmContext* ctx) {
    if (!ctx || !ctx->vm) {
        return JvmBridgeError::JVM_ATTACH_THREAD_FAILED;
    }

    JNIEnv* jni_env = nullptr;
    jint result = ctx->vm->AttachCurrentThread((void**)&jni_env, nullptr);

    if (result != JNI_OK) {
        return JvmBridgeError::JVM_ATTACH_THREAD_FAILED;
    }

    ctx->jni_env = jni_env;
    return JvmBridgeError::JVM_OK;
}

JvmBridgeError jvm_bridge_detach_thread(JvmContext* ctx) {
    if (!ctx || !ctx->vm) {
        return JvmBridgeError::JVM_DETACH_FAILED;
    }

    jint result = ctx->vm->DetachCurrentThread();

    if (result != JNI_OK) {
        return JvmBridgeError::JVM_DETACH_FAILED;
    }

    ctx->jni_env = nullptr;
    return JvmBridgeError::JVM_OK;
}

const char* jvm_bridge_error_string(JvmBridgeError error) {
    switch (error) {
        case JvmBridgeError::JVM_OK:
            return "JVM bridge OK";
        case JvmBridgeError::JVM_NO_VMS:
            return "No JVM found (timeout after 2s backoff)";
        case JvmBridgeError::JVM_GETENV_FAILED:
            return "GetEnv failed - JVMTI environment unavailable";
        case JvmBridgeError::JVM_ADD_CAPABILITIES_FAILED:
            return "AddCapabilities failed - required JVMTI capabilities not available";
        case JvmBridgeError::JVM_ATTACH_THREAD_FAILED:
            return "AttachCurrentThread failed - cannot attach native thread to JVM";
        case JvmBridgeError::JVM_DETACH_FAILED:
            return "DetachCurrentThread failed";
        case JvmBridgeError::JVM_INVALID_VERSION:
            return "JVMTI version not supported";
        default:
            return "Unknown JVM bridge error";
    }
}
