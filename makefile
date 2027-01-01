# Builds the JNI display libraries, the notification area icon library, the display info overlay library, the window
# placement library, and the app launcher.
# Update JAVA_HOME and MINGW to the local JDK and MinGW-w64 install locations.
CXX ?= g++
CXXSTD ?= --std=c++20
OPT ?= -O2
WINDRES ?= windres
RCFLAGS ?= --codepage=65001 -O coff

# Empty by default to avoid passing unsupported options to g++ in some environments
TOOLCHAIN_FLAGS ?=

JAVA_HOME ?= C:\jdk27
JAVAC ?= $(subst \,/,$(JAVA_HOME))/bin/javac
MINGW ?= C:\msys64\mingw64
GCCVER := $(shell $(CXX) -dumpfullversion)

# Package directories of the Java types the JNI headers are generated from
DISPLAY_DIR = src/main/java/com/dhk/display
INPUT_DIR = src/main/java/com/dhk/input
TRAY_DIR = src/main/java/com/dhk/tray
OVERLAY_DIR = src/main/java/com/dhk/overlay
WINDOW_DIR = src/main/java/com/dhk/window

COMMON_DEFS = -DUNICODE -D_UNICODE -D_WIN32 -D_WINDOWS -DWIN32_LEAN_AND_MEAN -D_WIN32_WINNT=0x0A00 -DWINVER=0x0A00

INCLUDES = -I"$(JAVA_HOME)\include" -I"$(JAVA_HOME)\include\win32" -I"$(MINGW)\include" \
	-I"$(MINGW)\include\c++\$(GCCVER)" -I"$(MINGW)\lib\gcc\x86_64-w64-mingw32\$(GCCVER)\include" \
	-I"$(MINGW)\lib\gcc\x86_64-w64-mingw32\$(GCCVER)\include-fixed"

CXXFLAGS = $(CXXSTD) $(OPT) $(COMMON_DEFS) $(INCLUDES) $(TOOLCHAIN_FLAGS)
LDFLAGS = -shared -static
LAUNCHER_LDFLAGS = -static -mwindows -municode -s -Wl,--gc-sections

.PHONY: clean header dll launcher all

# Remove every generated header, intermediate resource object, and built binary
clean:
	rm -f jni/com_dhk_display_GetDisplay.h
	rm -f jni/com_dhk_display_SetDisplay.h
	rm -f jni/com_dhk_display_StableDisplayId.h
	rm -f jni/com_dhk_display_DisplayEventNotifier.h
	rm -f jni/com_dhk_tray_SystemTrayIcon.h
	rm -f jni/com_dhk_input_NativeInputHook.h
	rm -f jni/com_dhk_overlay_DisplayInfoOverlay.h
	rm -f jni/com_dhk_window_WindowPlacement.h
	rm -f *.res.o
	rm -f *.dll
	rm -f distribution/GetDisplay.dll
	rm -f distribution/SetDisplay.dll
	rm -f distribution/StableDisplayId.dll
	rm -f distribution/DisplayEventNotifier.dll
	rm -f distribution/SystemTrayIcon.dll
	rm -f distribution/NativeInputHook.dll
	rm -f distribution/DisplayInfoOverlay.dll
	rm -f distribution/WindowPlacement.dll
	rm -f distribution/DisplayHotKeysLauncher.exe

# Generate the JNI headers. javac -h runs with no classpath, so each library's types compile together standalone,
# and the .class files emitted as a side effect are removed since the application build compiles the real classes
header:
	mkdir -p jni

	$(JAVAC) -h jni $(DISPLAY_DIR)/GetDisplay.java
	rm -f $(DISPLAY_DIR)/GetDisplay.class

	$(JAVAC) -h jni $(DISPLAY_DIR)/DisplaySettingsRequest.java $(DISPLAY_DIR)/SetDisplay.java
	rm -f $(DISPLAY_DIR)/DisplaySettingsRequest.class
	rm -f $(DISPLAY_DIR)/SetDisplay.class

	$(JAVAC) -h jni $(DISPLAY_DIR)/StableDisplayId.java
	rm -f $(DISPLAY_DIR)/StableDisplayId.class

	# The notifier also reports shell restarts and working area changes, whose listeners live with the window code
	$(JAVAC) -h jni $(DISPLAY_DIR)/IDisplayChangeListener.java $(WINDOW_DIR)/IShellRestartListener.java \
		$(WINDOW_DIR)/IWorkingAreaChangeListener.java $(DISPLAY_DIR)/DisplayEventNotifier.java
	rm -f $(DISPLAY_DIR)/IDisplayChangeListener.class
	rm -f $(WINDOW_DIR)/IShellRestartListener.class
	rm -f $(WINDOW_DIR)/IWorkingAreaChangeListener.class
	rm -f $(DISPLAY_DIR)/DisplayEventNotifier.class

	$(JAVAC) -h jni $(TRAY_DIR)/ITrayIconListener.java $(TRAY_DIR)/ITrayIconRenderer.java \
		$(TRAY_DIR)/SystemTrayIcon.java
	rm -f $(TRAY_DIR)/ITrayIconListener.class
	rm -f $(TRAY_DIR)/ITrayIconRenderer.class
	rm -f $(TRAY_DIR)/SystemTrayIcon*.class

	$(JAVAC) -h jni $(INPUT_DIR)/NativeKeyEvent.java $(INPUT_DIR)/INativeKeyListener.java \
		$(INPUT_DIR)/INativeMouseListener.java $(INPUT_DIR)/NativeInputHook.java
	rm -f $(INPUT_DIR)/NativeKeyEvent.class
	rm -f $(INPUT_DIR)/INativeKeyListener.class
	rm -f $(INPUT_DIR)/INativeMouseListener.class
	rm -f $(INPUT_DIR)/NativeInputHook.class

	$(JAVAC) -h jni $(OVERLAY_DIR)/DisplayInfoOverlay.java
	rm -f $(OVERLAY_DIR)/DisplayInfoOverlay.class

	$(JAVAC) -h jni $(WINDOW_DIR)/WindowPlacement.java
	rm -f $(WINDOW_DIR)/WindowPlacement*.class

# Build the JNI libraries. Each version-info resource is compiled first so its DLL carries the Details-tab metadata
dll:
	$(WINDRES) $(RCFLAGS) jni/GetDisplay.rc GetDisplay.res.o
	$(CXX) $(CXXFLAGS) $(LDFLAGS) jni/com_dhk_display_GetDisplay.cpp jni/DisplayConfig.cpp \
		GetDisplay.res.o -ldxgi -o GetDisplay.dll

	$(WINDRES) $(RCFLAGS) jni/SetDisplay.rc SetDisplay.res.o
	$(CXX) $(CXXFLAGS) $(LDFLAGS) jni/com_dhk_display_SetDisplay.cpp jni/DisplayConfig.cpp jni/ArrangeDisplay.cpp \
		SetDisplay.res.o -o SetDisplay.dll

	$(WINDRES) $(RCFLAGS) jni/StableDisplayId.rc StableDisplayId.res.o
	$(CXX) $(CXXFLAGS) $(LDFLAGS) jni/com_dhk_display_StableDisplayId.cpp jni/DisplayConfig.cpp \
		StableDisplayId.res.o -o StableDisplayId.dll

	$(WINDRES) $(RCFLAGS) jni/DisplayEventNotifier.rc DisplayEventNotifier.res.o
	$(CXX) $(CXXFLAGS) $(LDFLAGS) jni/com_dhk_display_DisplayEventNotifier.cpp jni/DisplayConfig.cpp \
		DisplayEventNotifier.res.o -o DisplayEventNotifier.dll

	$(WINDRES) $(RCFLAGS) jni/SystemTrayIcon.rc SystemTrayIcon.res.o
	$(CXX) $(CXXFLAGS) $(LDFLAGS) jni/com_dhk_tray_SystemTrayIcon.cpp SystemTrayIcon.res.o \
		-lshell32 -lgdi32 -lshcore -ldwmapi -o SystemTrayIcon.dll

	$(WINDRES) $(RCFLAGS) jni/NativeInputHook.rc NativeInputHook.res.o
	$(CXX) $(CXXFLAGS) $(LDFLAGS) jni/com_dhk_input_NativeInputHook.cpp NativeInputHook.res.o \
		-luser32 -o NativeInputHook.dll

	$(WINDRES) $(RCFLAGS) jni/DisplayInfoOverlay.rc DisplayInfoOverlay.res.o
	$(CXX) $(CXXFLAGS) $(LDFLAGS) jni/com_dhk_overlay_DisplayInfoOverlay.cpp DisplayInfoOverlay.res.o \
		-lgdi32 -lshcore -o DisplayInfoOverlay.dll

	# The window placement library reaches native windows through the JDK's AWT native interface, linked from the JDK
	$(WINDRES) $(RCFLAGS) jni/WindowPlacement.rc WindowPlacement.res.o
	$(CXX) $(CXXFLAGS) $(LDFLAGS) jni/com_dhk_window_WindowPlacement.cpp WindowPlacement.res.o \
		-L"$(JAVA_HOME)\lib" -ljawt -lshcore -o WindowPlacement.dll

	# The resources are linked in by now, so drop the intermediates instead of leaving them in the project root
	rm -f GetDisplay.res.o SetDisplay.res.o StableDisplayId.res.o DisplayEventNotifier.res.o SystemTrayIcon.res.o \
		NativeInputHook.res.o DisplayInfoOverlay.res.o WindowPlacement.res.o

	mkdir -p distribution
	cp -f GetDisplay.dll SetDisplay.dll StableDisplayId.dll DisplayEventNotifier.dll SystemTrayIcon.dll \
		NativeInputHook.dll DisplayInfoOverlay.dll WindowPlacement.dll distribution/

# Build the unelevated launcher that starts the elevated app through its scheduled task. The resource script embeds
# the asInvoker manifest, so the launcher itself never triggers elevation
launcher:
	mkdir -p distribution

	# Unlike the libraries, nothing loads this from the project root, so link it straight into the packaging folder
	$(WINDRES) $(RCFLAGS) jni/DisplayHotKeysLauncher.rc DisplayHotKeysLauncher.res.o
	$(CXX) $(CXXFLAGS) -ffunction-sections -fdata-sections jni/DisplayHotKeysLauncher.cpp \
		DisplayHotKeysLauncher.res.o $(LAUNCHER_LDFLAGS) -lole32 -loleaut32 -ltaskschd -lshell32 -luuid \
		-o distribution/DisplayHotKeysLauncher.exe

	# The resource is linked in by now, so drop the intermediate instead of leaving it in the project root
	rm -f DisplayHotKeysLauncher.res.o

# Full clean rebuild of the headers, libraries, and launcher
all: clean header dll launcher
