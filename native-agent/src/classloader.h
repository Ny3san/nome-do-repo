#pragma once
#include <jni.h>

// Forward declaration para evitar dependência circular
struct JvmContext;

// Tipo de ClassLoader encontrado
enum class ClassLoaderKind {
    KNOT,       // Fabric KnotClassLoader (preferido)
    URL,        // java.net.URLClassLoader
    SYSTEM,     // java.lang.ClassLoader (System)
    UNKNOWN     // Tipo desconhecido
};

// Handle para ClassLoader descoberto
struct ClassLoaderHandle {
    jobject loader;              // Referência global ao ClassLoader
    ClassLoaderKind kind;        // Tipo de ClassLoader
    jvmtiEnv* jvmti;            // Referência JVMTI (não-global)
    JNIEnv* jni;                // Referência JNI (thread-local)
};

// Códigos de retorno para operações ClassLoader
enum class ClassLoaderError {
    LOADER_OK                   = 0x00,  // Encontrado com sucesso
    LOADER_KNOT_FOUND           = 0x01,  // KnotClassLoader localizado
    LOADER_URL_FOUND            = 0x02,  // URLClassLoader (fallback)
    LOADER_SYSTEM_FOUND         = 0x03,  // SystemClassLoader (último recurso)
    LOADER_NOT_FOUND            = 0x64,  // Nenhum candidato (100)
    LOADER_JVMTI_ERROR          = 0x65,  // Erro JVMTI (101)
    LOADER_JNI_EXCEPTION        = 0x66,  // Exceção Java (102)
    LOADER_TIMEOUT              = 0x67,  // Timeout na busca (103)
    LOADER_INVALID_CONTEXT      = 0x68,  // Contexto inválido (104)
};

// Descobrir ClassLoader no processo Minecraft
// Estratégias:
//   1. JVMTI GetLoadedClasses → buscar KnotClassLoader
//   2. GetAllThreads → enumerar threads → getContextClassLoader()
//   3. URLClassLoader direto
//   4. SystemClassLoader (fallback)
ClassLoaderHandle classloader_discover(JvmContext* jvm_ctx);

// Validar ClassLoader
// Tenta carregar classe âncora net.minecraft.client.MinecraftClient
bool classloader_validate(ClassLoaderHandle* loader);

// Converter erro para string descritiva
const char* classloader_error_string(ClassLoaderError error);

// Liberar referências globais no ClassLoaderHandle
void classloader_cleanup(ClassLoaderHandle* loader);
