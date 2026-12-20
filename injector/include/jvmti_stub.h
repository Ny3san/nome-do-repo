/* JVMTI 1.2 Stub - Apenas definições necessárias para compilar */
#ifndef __JVMTI_H__
#define __JVMTI_H__

#include <jni.h>

#ifdef __cplusplus
extern "C" {
#endif

/* jthread - opaque reference to Java thread */
typedef jobject jthread;

/* Versões JVMTI */
#define JVMTI_VERSION_1_0 0x30010000
#define JVMTI_VERSION_1_1 0x30010100
#define JVMTI_VERSION_1_2 0x30010200

#define JVMTI_VERSION JVMTI_VERSION_1_2

/* Return codes */
typedef jint jvmtiError;
#define JVMTI_ERROR_NONE 0

/* Avoid JVMTI_OK if not defined */
#define JVMTI_OK JVMTI_ERROR_NONE

/* Env opaque type */
struct jvmtiEnv_;
typedef struct jvmtiEnv_ jvmtiEnv;

/* Capabilities structure */
typedef struct {
    unsigned int can_tag_objects : 1;
    unsigned int can_generate_field_modification_events : 1;
    unsigned int can_generate_field_access_events : 1;
    unsigned int can_get_bytecodes : 1;
    unsigned int can_get_constant_pool : 1;
    unsigned int can_get_source_file_name : 1;
    unsigned int can_get_line_numbers : 1;
    unsigned int can_get_source_debug_extension : 1;
    unsigned int can_access_local_variables : 1;
    unsigned int can_maintain_original_method_order : 1;
    unsigned int can_generate_single_step_events : 1;
    unsigned int can_generate_exception_events : 1;
    unsigned int can_generate_frame_pop_events : 1;
    unsigned int can_generate_breakpoint_events : 1;
    unsigned int can_suspend : 1;
    unsigned int can_redefine_classes : 1;
    unsigned int can_get_current_thread_cpu_time : 1;
    unsigned int can_get_thread_cpu_time : 1;
    unsigned int can_generate_method_entry_events : 1;
    unsigned int can_generate_method_exit_events : 1;
    unsigned int can_generate_all_class_hook_events : 1;
    unsigned int can_generate_compiled_method_load_events : 1;
    unsigned int can_generate_monitor_events : 1;
    unsigned int can_generate_vm_object_alloc_events : 1;
    unsigned int can_generate_native_method_bind_events : 1;
    unsigned int can_generate_garbage_collection_events : 1;
    unsigned int can_generate_object_free_events : 1;
    unsigned int can_force_early_return : 1;
    unsigned int can_get_owned_monitor_info : 1;
    unsigned int can_get_current_contended_monitor : 1;
    unsigned int can_get_monitor_info : 1;
    unsigned int can_pop_frame : 1;
    unsigned int can_get_java_stack_trace_local : 1;
    unsigned int can_get_stack_trace : 1;
    unsigned int can_generate_unanticipated_error_events : 1;
    unsigned int can_set_vm_object_alloc_tracking_mode : 1;
    unsigned int can_generate_sampled_object_alloc_events : 1;
    unsigned int can_get_all_threads : 1;
    unsigned int can_get_loaded_classes : 1;
} jvmtiCapabilities;

/* Event callback constants and types */
typedef jint jvmtiEvent;
typedef jint jvmtiEventMode;

#define JVMTI_EVENT_VM_INIT 60
#define JVMTI_ENABLE 1
#define JVMTI_DISABLE 0

/* Event callback structure */
typedef void (JNICALL *jvmtiEventVMInit)(jvmtiEnv *jvmti_env, JNIEnv *jni_env, jthread thread);

typedef struct {
    jvmtiEventVMInit VMInit;
    /* ... outros eventos omitidos ... */
} jvmtiEventCallbacks;

/* JVMTI Function Pointers */
typedef struct jvmtiEnv_ {
    jvmtiError (*AddCapabilities)(jvmtiEnv *env, const jvmtiCapabilities *capabilities);
    jvmtiError (*SetEventCallbacks)(jvmtiEnv *env, const jvmtiEventCallbacks *callbacks, jint size);
    jvmtiError (*SetEventNotificationMode)(jvmtiEnv *env, jvmtiEventMode mode, jvmtiEvent event_type, jthread event_thread);
    jvmtiError (*GetLoadedClasses)(jvmtiEnv *env, jint *class_count, jclass **classes);
    jvmtiError (*GetAllThreads)(jvmtiEnv *env, jint *thread_count, jthread **threads);
} jvmtiEnv;

#ifdef __cplusplus
}
#endif

#endif /* __JVMTI_H__ */
