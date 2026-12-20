#include <windows.h>
#include <jni.h>
#include <cstdio>

// Forward declares para Fases 3-6 (akan linkadas)
struct JvmContext;
struct ClassLoaderHandle;
struct JarLoaderHandle;
struct EntrypointHandle;

extern "C" {
    // Fase 3
    struct JvmContext jvm_bridge_init();
    int jvm_bridge_attach_thread(struct JvmContext* ctx);
    int jvm_bridge_detach_thread(struct JvmContext* ctx);

    // Fase 4
    struct ClassLoaderHandle classloader_discover(struct JvmContext* jvm_ctx);
    bool classloader_validate(struct ClassLoaderHandle* loader);
    void classloader_cleanup(struct ClassLoaderHandle* loader);

    // Fase 5
    struct JarLoaderHandle jar_loader_attach(JNIEnv* env, jobject loader, const char* jar_path);
    bool jar_loader_validate(JNIEnv* env, struct JarLoaderHandle* handle);
    void jar_loader_cleanup(JNIEnv* env, struct JarLoaderHandle* handle);

    // Fase 6
    struct EntrypointHandle entrypoint_find(JNIEnv* env, jobject loader,
        const char* class_name, const char* method_name, const char* method_signature);
    int entrypoint_invoke(JNIEnv* env, struct EntrypointHandle* handle);
    void entrypoint_cleanup(JNIEnv* env, struct EntrypointHandle* handle);
}

// Log para arquivo
void log_event(const char* event) {
    FILE* f = fopen("C:\Users\user\AppData\Local\Temp\\injector_log.txt", "a");
    if (f) {
        fprintf(f, "[LOG] %s\n", event);
        fflush(f);
        fclose(f);
    }
}

// Mostrar feedback pop-up + log
void show_popup(const char* title, const char* msg) {
    char fullMsg[512];
    sprintf_s(fullMsg, sizeof(fullMsg), "%s", msg);
    log_event(fullMsg);
    MessageBoxA(nullptr, msg, title, MB_ICONINFORMATION | MB_OK);
}

// Entry point com Fases 3-4
BOOL WINAPI DllMain(HINSTANCE hinstDLL, DWORD fdwReason, LPVOID lpvReserved) {
    switch (fdwReason) {
        case DLL_PROCESS_ATTACH: {
            show_popup("Injector", "[✓] DLL Injetada!\nFase 3-4 iniciando...");

            // ===== FASE 3: JVM BRIDGE =====
            show_popup("Fase 3", "Obtendo JVM...");
            JvmContext jvm_ctx = jvm_bridge_init();

            if (!jvm_ctx.vm) {
                show_popup("ERRO", "JVM nao obtida");
                return FALSE;
            }

            show_popup("Fase 3", "Anexando thread...");
            if (jvm_bridge_attach_thread(&jvm_ctx) != 0) {
                show_popup("ERRO", "Falha ao anexar");
                return FALSE;
            }

            show_popup("Fase 3", "[✓] JVM Bridge OK!");

            // ===== FASE 4: CLASSLOADER =====
            show_popup("Fase 4", "Descobrindo ClassLoader...");
            ClassLoaderHandle loader = classloader_discover(&jvm_ctx);

            if (!loader.loader) {
                show_popup("ERRO", "ClassLoader nao encontrado");
                jvm_bridge_detach_thread(&jvm_ctx);
                return FALSE;
            }

            show_popup("Fase 4", "Validando ClassLoader...");
            if (!classloader_validate(&loader)) {
                show_popup("AVISO", "ClassLoader nao validado");
            } else {
                show_popup("Fase 4", "[✓] ClassLoader OK!");
            }

            classloader_cleanup(&loader);
            jvm_bridge_detach_thread(&jvm_ctx);

            show_popup("SUCESSO!", "Fases 3-4 completas!\nProximo: Fase 5");

            return TRUE;
        }

        case DLL_PROCESS_DETACH: {
            return TRUE;
        }

        case DLL_THREAD_ATTACH:
        case DLL_THREAD_DETACH:
        default:
            return TRUE;
    }
}

