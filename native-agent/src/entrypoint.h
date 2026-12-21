#pragma once
#include <jni.h>

// Fase 6: Entrypoint Invocation - Executar método Java no módulo

struct EntrypointHandle {
    jclass target_class;      // Classe alvo encontrada
    jmethodID method;         // Método a ser invocado
    jobject instance;         // Instância (se método não-estático)
    bool is_static;           // true se método é estático
    char error_msg[256];      // Mensagem de erro
};

enum class EntrypointError {
    ENTRY_OK = 0,
    ENTRY_CLASS_NOT_FOUND,
    ENTRY_METHOD_NOT_FOUND,
    ENTRY_INVALID_SIGNATURE,
    ENTRY_INSTANTIATION_FAILED,
    ENTRY_INVOCATION_FAILED,
    ENTRY_EXCEPTION_THROWN,
    ENTRY_UNKNOWN_ERROR
};

// APIs públicas
struct EntrypointHandle entrypoint_find(JNIEnv* env, jobject loader,
    const char* class_name, const char* method_name, const char* method_signature);

EntrypointError entrypoint_invoke(JNIEnv* env, struct EntrypointHandle* handle);

void entrypoint_cleanup(JNIEnv* env, struct EntrypointHandle* handle);

const char* entrypoint_error_string(EntrypointError err);
