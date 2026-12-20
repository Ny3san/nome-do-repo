#include "classloader.h"
#include <cstring>

// Estratégia 1: JVMTI GetLoadedClasses → buscar KnotClassLoader
static ClassLoaderHandle classloader_find_knot(JvmContext* jvm_ctx) {
    ClassLoaderHandle result = { nullptr, ClassLoaderKind::UNKNOWN, nullptr, nullptr };

    if (!jvm_ctx || !jvm_ctx->jvmti_env || !jvm_ctx->jni_env) {
        return result;
    }

    // TODO: Fase 4 - Implementar GetLoadedClasses e buscar KnotClassLoader
    // GetLoadedClasses retorna array de jclass
    // Filtrar por nome: Lnet/fabricmc/loader/impl/launch/knot/KnotClassLoader;
    // Validar com FindClass("net/minecraft/client/MinecraftClient")

    return result;
}

// Estratégia 2: GetAllThreads → enumerar threads → getContextClassLoader()
static ClassLoaderHandle classloader_find_via_threads(JvmContext* jvm_ctx) {
    ClassLoaderHandle result = { nullptr, ClassLoaderKind::UNKNOWN, nullptr, nullptr };

    if (!jvm_ctx || !jvm_ctx->jvmti_env || !jvm_ctx->jni_env) {
        return result;
    }

    // TODO: Fase 4 - Implementar GetAllThreads
    // Para cada thread: Thread.currentThread() → getContextClassLoader()
    // Verificar se é KnotClassLoader (via getName ou isAssignableFrom)

    return result;
}

// Estratégia 3: URLClassLoader direto
static ClassLoaderHandle classloader_find_url_loader(JvmContext* jvm_ctx) {
    ClassLoaderHandle result = { nullptr, ClassLoaderKind::UNKNOWN, nullptr, nullptr };

    if (!jvm_ctx || !jvm_ctx->jni_env) {
        return result;
    }

    // TODO: Fase 4 - Buscar URLClassLoader já carregado
    // FindClass("java/net/URLClassLoader")
    // Verificar que não é SystemClassLoader

    return result;
}

// Estratégia 4: SystemClassLoader (fallback)
static ClassLoaderHandle classloader_find_system_loader(JvmContext* jvm_ctx) {
    ClassLoaderHandle result = { nullptr, ClassLoaderKind::SYSTEM, nullptr, nullptr };

    if (!jvm_ctx || !jvm_ctx->jni_env) {
        return result;
    }

    JNIEnv* env = jvm_ctx->jni_env;

    // ClassLoader.getSystemClassLoader()
    jclass classLoader = env->FindClass("java/lang/ClassLoader");
    if (!classLoader) {
        env->ExceptionClear();
        return { nullptr, ClassLoaderKind::UNKNOWN, nullptr, nullptr };
    }

    jmethodID getSystemMethod = env->GetStaticMethodID(classLoader, "getSystemClassLoader", "()Ljava/lang/ClassLoader;");
    if (!getSystemMethod) {
        env->ExceptionClear();
        env->DeleteLocalRef(classLoader);
        return { nullptr, ClassLoaderKind::UNKNOWN, nullptr, nullptr };
    }

    jobject systemLoader = env->CallStaticObjectMethod(classLoader, getSystemMethod);
    if (!systemLoader) {
        env->ExceptionClear();
        env->DeleteLocalRef(classLoader);
        return { nullptr, ClassLoaderKind::UNKNOWN, nullptr, nullptr };
    }

    // Criar referência global
    jobject globalRef = env->NewGlobalRef(systemLoader);
    env->DeleteLocalRef(systemLoader);
    env->DeleteLocalRef(classLoader);

    result.loader = globalRef;
    result.kind = ClassLoaderKind::SYSTEM;
    result.jvmti = jvm_ctx->jvmti_env;
    result.jni = env;

    return result;
}

ClassLoaderHandle classloader_discover(JvmContext* jvm_ctx) {
    ClassLoaderHandle result = { nullptr, ClassLoaderKind::UNKNOWN, nullptr, nullptr };

    if (!jvm_ctx || !jvm_ctx->vm || !jvm_ctx->jni_env) {
        return result;
    }

    // Estratégia 1: Buscar KnotClassLoader via JVMTI
    result = classloader_find_knot(jvm_ctx);
    if (result.loader) {
        return result;
    }

    // Estratégia 2: Enumerar threads
    result = classloader_find_via_threads(jvm_ctx);
    if (result.loader) {
        return result;
    }

    // Estratégia 3: URLClassLoader direto
    result = classloader_find_url_loader(jvm_ctx);
    if (result.loader) {
        return result;
    }

    // Estratégia 4: SystemClassLoader (sempre funciona)
    result = classloader_find_system_loader(jvm_ctx);
    return result;
}

bool classloader_validate(ClassLoaderHandle* loader) {
    if (!loader || !loader->loader || !loader->jni) {
        return false;
    }

    JNIEnv* env = loader->jni;

    // Tentar FindClass de classe anchor MinecraftClient
    jclass minecraftClient = env->FindClass("net/minecraft/client/MinecraftClient");
    if (minecraftClient) {
        env->DeleteLocalRef(minecraftClient);
        return true;  // ClassLoader válido
    }

    // Limpar exceção
    env->ExceptionClear();
    return false;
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
