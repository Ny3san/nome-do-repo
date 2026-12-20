#include "jar_loader.h"
#include <cstring>
#include <cstdio>

const char* jar_loader_error_string(JarLoaderError err) {
    switch (err) {
        case JarLoaderError::JAR_OK:
            return "JAR carregado com sucesso";
        case JarLoaderError::JAR_LOADER_NULL:
            return "ClassLoader eh NULL";
        case JarLoaderError::JAR_INVALID_PATH:
            return "Caminho JAR invalido";
        case JarLoaderError::JAR_URL_CREATION_FAILED:
            return "Falha ao criar URL do JAR";
        case JarLoaderError::JAR_ADDURL_FAILED:
            return "Falha ao chamar URLClassLoader.addURL()";
        case JarLoaderError::JAR_VALIDATION_FAILED:
            return "Validacao do JAR falhou";
        default:
            return "Erro desconhecido";
    }
}

struct JarLoaderHandle jar_loader_attach(JNIEnv* env, jobject loader, const char* jar_path) {
    struct JarLoaderHandle result = {nullptr, nullptr, false, ""};

    // Validação: ClassLoader não pode ser null
    if (!loader) {
        strcpy_s(result.error_msg, sizeof(result.error_msg), "ClassLoader is NULL");
        return result;
    }

    // Validação: JAR path não pode ser vazio
    if (!jar_path || strlen(jar_path) == 0) {
        strcpy_s(result.error_msg, sizeof(result.error_msg), "JAR path is empty");
        return result;
    }

    // Fase 5.1: Converter caminho local para URL ("file:///path/to/jar")
    // Estratégia: usar java.net.URL(String) constructor
    jclass url_class = env->FindClass("java/net/URL");
    if (!url_class) {
        strcpy_s(result.error_msg, sizeof(result.error_msg), "Cannot find java/net/URL");
        return result;
    }

    // Construir URL como "file:///<path>"
    char url_string[512];
    snprintf(url_string, sizeof(url_string), "file:///%s", jar_path);

    // Substituir backslashes por forward slashes (Windows compat)
    for (int i = 0; url_string[i]; i++) {
        if (url_string[i] == '\\') {
            url_string[i] = '/';
        }
    }

    // Criar java.net.URL object
    jmethodID url_constructor = env->GetMethodID(url_class, "<init>", "(Ljava/lang/String;)V");
    if (!url_constructor) {
        strcpy_s(result.error_msg, sizeof(result.error_msg), "Cannot find URL constructor");
        return result;
    }

    jstring jurl = env->NewStringUTF(url_string);
    jobject url_obj = env->NewObject(url_class, url_constructor, jurl);
    env->DeleteLocalRef(jurl);

    if (!url_obj || env->ExceptionCheck()) {
        env->ExceptionClear();
        strcpy_s(result.error_msg, sizeof(result.error_msg), "Failed to create URL object");
        return result;
    }

    // Fase 5.2: Chamar addURL(URL) no URLClassLoader
    // java.net.URLClassLoader.addURL(java.net.URL url)
    jclass loader_class = env->GetObjectClass(loader);
    if (!loader_class) {
        strcpy_s(result.error_msg, sizeof(result.error_msg), "Cannot get ClassLoader class");
        env->DeleteLocalRef(url_obj);
        return result;
    }

    // Procurar método addURL - pode ser protected, tentar via reflection
    jmethodID addurl = env->GetMethodID(loader_class, "addURL", "(Ljava/net/URL;)V");

    if (!addurl && env->ExceptionCheck()) {
        env->ExceptionClear();

        // Se não encontrou, tentar com getDeclaredMethod via reflection
        // java.lang.Class.getDeclaredMethod()
        jclass class_class = env->FindClass("java/lang/Class");
        jmethodID get_declared = env->GetMethodID(class_class, "getDeclaredMethod",
            "(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;");

        if (get_declared) {
            // Construir array de classes (vazio neste caso, ou com URL.class)
            jclass url_class_ref = env->FindClass("java/net/URL");
            jobjectArray param_types = env->NewObjectArray(1,
                env->FindClass("java/lang/Class"), nullptr);
            env->SetObjectArrayElement(param_types, 0, url_class_ref);

            jstring method_name = env->NewStringUTF("addURL");
            jobject method_obj = env->CallObjectMethod(loader_class, get_declared,
                method_name, param_types);
            env->DeleteLocalRef(method_name);
            env->DeleteLocalRef(param_types);

            if (method_obj && !env->ExceptionCheck()) {
                // Chamar setAccessible(true) para acessar método protected
                jclass method_class = env->FindClass("java/lang/reflect/Method");
                jmethodID set_accessible = env->GetMethodID(method_class, "setAccessible", "(Z)V");
                env->CallVoidMethod(method_obj, set_accessible, JNI_TRUE);

                // Invocar o método
                jmethodID invoke = env->GetMethodID(method_class, "invoke",
                    "(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;");

                jobjectArray args = env->NewObjectArray(1,
                    env->FindClass("java/net/URL"), nullptr);
                env->SetObjectArrayElement(args, 0, url_obj);

                jobject invoke_result = env->CallObjectMethod(method_obj, invoke, loader, args);
                env->DeleteLocalRef(args);

                if (!env->ExceptionCheck()) {
                    result.attached = true;
                    result.url_obj = env->NewGlobalRef(url_obj);
                    result.loader = env->NewGlobalRef(loader);
                } else {
                    env->ExceptionClear();
                    strcpy_s(result.error_msg, sizeof(result.error_msg),
                        "invoke() failed for addURL");
                }

                env->DeleteLocalRef(method_obj);
            }
        }
    } else if (addurl) {
        // addURL encontrado diretamente
        env->CallVoidMethod(loader, addurl, url_obj);

        if (!env->ExceptionCheck()) {
            result.attached = true;
            result.url_obj = env->NewGlobalRef(url_obj);
            result.loader = env->NewGlobalRef(loader);
        } else {
            env->ExceptionClear();
            strcpy_s(result.error_msg, sizeof(result.error_msg), "addURL() threw exception");
        }
    }

    env->DeleteLocalRef(url_obj);
    env->DeleteLocalRef(url_class);
    env->DeleteLocalRef(loader_class);

    return result;
}

bool jar_loader_validate(JNIEnv* env, struct JarLoaderHandle* handle) {
    if (!handle || !handle->loader) {
        return false;
    }

    // Validação: tentar FindClass de uma classe esperada no JAR
    // Para Minecraft: net.minecraft.client.MinecraftClient
    jclass mc_class = env->FindClass("net/minecraft/client/MinecraftClient");

    if (mc_class) {
        env->DeleteLocalRef(mc_class);
        return true;
    }

    env->ExceptionClear();
    return false;
}

void jar_loader_cleanup(JNIEnv* env, struct JarLoaderHandle* handle) {
    if (!handle) {
        return;
    }

    if (handle->url_obj) {
        env->DeleteGlobalRef(handle->url_obj);
        handle->url_obj = nullptr;
    }

    if (handle->loader) {
        env->DeleteGlobalRef(handle->loader);
        handle->loader = nullptr;
    }

    handle->attached = false;
}
