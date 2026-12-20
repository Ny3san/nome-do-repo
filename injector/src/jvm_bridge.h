#pragma once
#include <cstdint>
#include <jni.h>
#include <jvmti_stub.h>

// Códigos de retorno para operações JVM Bridge
enum class JvmBridgeError : int {
    JVM_OK                     = 0x00,  // Sucesso
    JVM_NO_VMS                 = 0x01,  // Nenhuma JVM criada (timeout)
    JVM_GETENV_FAILED          = 0x02,  // GetEnv retornou erro
    JVM_ADD_CAPABILITIES_FAILED = 0x03,  // AddCapabilities falhou
    JVM_ATTACH_THREAD_FAILED   = 0x04,  // AttachCurrentThread falhou
    JVM_DETACH_FAILED          = 0x05,  // DetachCurrentThread falhou
    JVM_INVALID_VERSION        = 0x06,  // Versão JVMTI não suportada
};

// Struct contendo referências à JVM e ambientes
struct JvmContext {
    JavaVM*   vm;              // Ponteiro para JVM (global)
    JNIEnv*   jni_env;         // JNI environment para thread nativa
    jvmtiEnv* jvmti_env;       // JVMTI environment
    int       jvmti_version;   // Versão JVMTI obtida (1.1, 1.2, etc)
};

// Inicializar JVM Bridge: obter referências à JVM, JVMTI, e negociar capabilities
// Retorna: JvmContext preenchido se JVM_OK, caso contrário erro em .vm == nullptr
JvmContext jvm_bridge_init();

// Anexar thread nativa à JVM (cria JNIEnv para thread atual)
// Pré-condição: JvmContext obtido via jvm_bridge_init() com sucesso
// Retorna: JvmBridgeError indicando sucesso ou razão de falha
JvmBridgeError jvm_bridge_attach_thread(JvmContext* ctx);

// Desanexar thread nativa da JVM
// Pré-condição: thread foi anexada via jvm_bridge_attach_thread()
// Retorna: JvmBridgeError indicando sucesso ou razão de falha
JvmBridgeError jvm_bridge_detach_thread(JvmContext* ctx);

// Converter enum de erro para string descritiva
const char* jvm_bridge_error_string(JvmBridgeError error);

// Callback para JVMTI_EVENT_VM_INIT (usado internamente para detectar inicialização da JVM)
// Registrado automaticamente durante init()
void JNICALL jvm_bridge_vm_init_callback(jvmtiEnv* jvmti, JNIEnv* jni, jthread thread);
