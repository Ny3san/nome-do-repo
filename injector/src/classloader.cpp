#include "classloader.h"
#include <cstring>

ClassLoaderHandle classloader_discover(JvmContext* jvm_ctx) {
    ClassLoaderHandle result = { nullptr, ClassLoaderKind::UNKNOWN, nullptr, nullptr };

    if (!jvm_ctx || !jvm_ctx->vm || !jvm_ctx->jvmti_env || !jvm_ctx->jni_env) {
        return result;  // Contexto inválido
    }

    result.jvmti = jvm_ctx->jvmti_env;
    result.jni = jvm_ctx->jni_env;

    // TODO: Fase 4 - Implementar estratégias de descoberta:
    // 1. JVMTI GetLoadedClasses → filtrar KnotClassLoader
    // 2. GetAllThreads → enumerar threads
    // 3. URLClassLoader direto
    // 4. SystemClassLoader fallback

    return result;
}

bool classloader_validate(ClassLoaderHandle* loader) {
    if (!loader || !loader->loader || !loader->jni) {
        return false;
    }

    // TODO: Validar ClassLoader tentando carregar MinecraftClient
    // FindClass("net/minecraft/client/MinecraftClient")

    return true;
}

const char* classloader_error_string(ClassLoaderError error) {
    switch (error) {
        case ClassLoaderError::LOADER_OK:
            return "ClassLoader discovered successfully";
        case ClassLoaderError::LOADER_KNOT_FOUND:
            return "KnotClassLoader (Fabric) located";
        case ClassLoaderError::LOADER_URL_FOUND:
            return "URLClassLoader located (fallback)";
        case ClassLoaderError::LOADER_SYSTEM_FOUND:
            return "SystemClassLoader located (last resort)";
        case ClassLoaderError::LOADER_NOT_FOUND:
            return "No suitable ClassLoader found";
        case ClassLoaderError::LOADER_JVMTI_ERROR:
            return "JVMTI error during discovery";
        case ClassLoaderError::LOADER_JNI_EXCEPTION:
            return "Java exception during discovery";
        case ClassLoaderError::LOADER_TIMEOUT:
            return "Discovery timeout (5 seconds)";
        case ClassLoaderError::LOADER_INVALID_CONTEXT:
            return "Invalid JvmContext provided";
        default:
            return "Unknown ClassLoader error";
    }
}

void classloader_cleanup(ClassLoaderHandle* loader) {
    if (!loader || !loader->jni || !loader->loader) {
        return;
    }

    // Liberar referência global ao ClassLoader
    loader->jni->DeleteGlobalRef(loader->loader);
    loader->loader = nullptr;
}
