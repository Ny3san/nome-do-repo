#include "entrypoint.h"
#include <cstring>
#include <cstdio>

const char* entrypoint_error_string(EntrypointError err) {
    switch (err) {
        case EntrypointError::ENTRY_OK:
            return "Entrypoint invocado com sucesso";
        case EntrypointError::ENTRY_CLASS_NOT_FOUND:
            return "Classe nao encontrada";
        case EntrypointError::ENTRY_METHOD_NOT_FOUND:
            return "Metodo nao encontrado";
        case EntrypointError::ENTRY_INVALID_SIGNATURE:
            return "Assinatura de metodo invalida";
        case EntrypointError::ENTRY_INSTANTIATION_FAILED:
            return "Falha ao instanciar classe";
        case EntrypointError::ENTRY_INVOCATION_FAILED:
            return "Falha ao invocar metodo";
        case EntrypointError::ENTRY_EXCEPTION_THROWN:
            return "Metodo lancou excecao";
        default:
            return "Erro desconhecido";
    }
}

struct EntrypointHandle entrypoint_find(JNIEnv* env, jobject loader,
    const char* class_name, const char* method_name, const char* method_signature) {

    struct EntrypointHandle result = {nullptr, nullptr, nullptr, false, ""};

    if (!env || !class_name || !method_name) {
        strcpy_s(result.error_msg, sizeof(result.error_msg), "Invalid parameters");
        return result;
    }

    // Fase 6.1: Encontrar a classe usando o ClassLoader
    // java.lang.ClassLoader.loadClass(String name)
    jclass loader_class = env->GetObjectClass(loader);
    if (!loader_class) {
        strcpy_s(result.error_msg, sizeof(result.error_msg), "Cannot get ClassLoader class");
        return result;
    }

    jmethodID load_class_method = env->GetMethodID(loader_class, "loadClass",
        "(Ljava/lang/String;)Ljava/lang/Class;");

    if (!load_class_method) {
        strcpy_s(result.error_msg, sizeof(result.error_msg), "Cannot find loadClass method");
        env->DeleteLocalRef(loader_class);
        return result;
    }

    // Converter nome da classe para formato Java (ex: "net.minecraft.Main" -> "net/minecraft/Main")
    char java_class_name[512];
    strcpy_s(java_class_name, sizeof(java_class_name), class_name);
    for (int i = 0; java_class_name[i]; i++) {
        if (java_class_name[i] == '.') {
            java_class_name[i] = '/';
        }
    }

    jstring jclass_name = env->NewStringUTF(java_class_name);
    jclass target_class = (jclass)env->CallObjectMethod(loader, load_class_method, jclass_name);
    env->DeleteLocalRef(jclass_name);
    env->DeleteLocalRef(loader_class);

    if (!target_class || env->ExceptionCheck()) {
        env->ExceptionClear();
        strcpy_s(result.error_msg, sizeof(result.error_msg), "loadClass() failed");
        return result;
    }

    // Fase 6.2: Encontrar o método na classe
    // Tentar GetMethodID (público)
    jmethodID method = env->GetMethodID(target_class, method_name, method_signature);

    bool is_static = false;
    if (!method && env->ExceptionCheck()) {
        env->ExceptionClear();

        // Tentar GetStaticMethodID
        method = env->GetStaticMethodID(target_class, method_name, method_signature);
        if (method) {
            is_static = true;
        } else if (env->ExceptionCheck()) {
            env->ExceptionClear();

            // Fallback: usar reflection para getDeclaredMethod
            jclass class_class = env->FindClass("java/lang/Class");
            jmethodID get_declared = env->GetMethodID(class_class, "getDeclaredMethod",
                "(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;");

            if (get_declared) {
                jstring method_name_str = env->NewStringUTF(method_name);
                jobjectArray param_types = env->NewObjectArray(0,
                    env->FindClass("java/lang/Class"), nullptr);

                jobject method_obj = env->CallObjectMethod(target_class, get_declared,
                    method_name_str, param_types);

                env->DeleteLocalRef(method_name_str);
                env->DeleteLocalRef(param_types);

                if (method_obj && !env->ExceptionCheck()) {
                    result.target_class = target_class;
                    result.method = (jmethodID)method_obj;
                    result.is_static = is_static;
                    strcpy_s(result.error_msg, sizeof(result.error_msg), "");
                    env->DeleteLocalRef(class_class);
                    return result;
                }

                env->ExceptionClear();
            }

            env->DeleteLocalRef(class_class);
            strcpy_s(result.error_msg, sizeof(result.error_msg), "Method not found");
            env->DeleteLocalRef(target_class);
            return result;
        }
    } else if (!method) {
        strcpy_s(result.error_msg, sizeof(result.error_msg), "Method not found");
        env->DeleteLocalRef(target_class);
        return result;
    }

    result.target_class = target_class;
    result.method = method;
    result.is_static = is_static;

    // Se não for estático, tentar instanciar a classe (opcional)
    if (!is_static) {
        jmethodID constructor = env->GetMethodID(target_class, "<init>", "()V");
        if (constructor) {
            jobject instance = env->NewObject(target_class, constructor);
            if (instance && !env->ExceptionCheck()) {
                result.instance = instance;
            } else {
                env->ExceptionClear();
                strcpy_s(result.error_msg, sizeof(result.error_msg), "Cannot instantiate class");
            }
        }
    }

    return result;
}

EntrypointError entrypoint_invoke(JNIEnv* env, struct EntrypointHandle* handle) {
    if (!handle || !handle->target_class || !handle->method) {
        return EntrypointError::ENTRY_INVALID_SIGNATURE;
    }

    // Fase 6.3: Invocar o método
    if (handle->is_static) {
        // Método estático: CallStaticVoidMethod
        env->CallStaticVoidMethod(handle->target_class, handle->method);
    } else {
        // Método de instância: CallVoidMethod
        if (!handle->instance) {
            return EntrypointError::ENTRY_INSTANTIATION_FAILED;
        }

        env->CallVoidMethod(handle->instance, handle->method);
    }

    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return EntrypointError::ENTRY_EXCEPTION_THROWN;
    }

    return EntrypointError::ENTRY_OK;
}

void entrypoint_cleanup(JNIEnv* env, struct EntrypointHandle* handle) {
    if (!handle) {
        return;
    }

    if (handle->target_class) {
        env->DeleteLocalRef(handle->target_class);
        handle->target_class = nullptr;
    }

    if (handle->instance) {
        env->DeleteLocalRef(handle->instance);
        handle->instance = nullptr;
    }

    handle->method = nullptr;
}
