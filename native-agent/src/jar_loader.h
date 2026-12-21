#pragma once
#include <jni.h>

// Fase 5: JAR Loader - Anexação de JAR ao ClassLoader

struct JarLoaderHandle {
    jobject loader;           // ClassLoader descoberto
    jobject url_obj;          // URL object criado
    bool attached;            // JAR foi anexado com sucesso
    char error_msg[256];      // Mensagem de erro se houver
};

enum class JarLoaderError {
    JAR_OK = 0,
    JAR_LOADER_NULL,
    JAR_INVALID_PATH,
    JAR_URL_CREATION_FAILED,
    JAR_ADDURL_FAILED,
    JAR_VALIDATION_FAILED,
    JAR_UNKNOWN_ERROR
};

// APIs públicas
struct JarLoaderHandle jar_loader_attach(JNIEnv* env, jobject loader, const char* jar_path);

bool jar_loader_validate(JNIEnv* env, struct JarLoaderHandle* handle);

void jar_loader_cleanup(JNIEnv* env, struct JarLoaderHandle* handle);

const char* jar_loader_error_string(JarLoaderError err);
