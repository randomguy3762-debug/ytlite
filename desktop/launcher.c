#include <windows.h>
#include <stdio.h>
#include <string.h>

int WINAPI WinMain(HINSTANCE h, HINSTANCE p, LPSTR c, int n) {
    char dir[MAX_PATH];
    GetModuleFileNameA(NULL, dir, MAX_PATH);
    char *s = strrchr(dir, '\\');
    if (s) *s = 0;

    char cmd[2 * MAX_PATH + 128];
    snprintf(cmd, sizeof cmd, "\"%s\\jre\\bin\\javaw.exe\" -Xmx256m -jar \"%s\\ytlite.jar\"", dir, dir);

    STARTUPINFOA si;
    PROCESS_INFORMATION pi;
    ZeroMemory(&si, sizeof si);
    si.cb = sizeof si;
    if (!CreateProcessA(NULL, cmd, NULL, NULL, FALSE, 0, NULL, dir, &si, &pi)) {
        MessageBoxA(NULL, "Could not start Java. Keep YTLite.exe next to the jre folder and ytlite.jar.", "YTLite", MB_ICONERROR);
        return 1;
    }
    return 0;
}
