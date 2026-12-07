// VoxCoach: replaces sherpa-onnx's java-api LibraryLoader/LibraryUtils, which unpack native libraries from a jar with
// java.nio.file (API 26+). On Android the libraries ship in the APK (lib/arm64-v8a); on a desktop JVM (unit tests)
// they are found through -Djava.library.path. libsherpa-onnx-jni pulls in libonnxruntime from the same directory.
//
// The other classes in this package are copied unchanged from sherpa-onnx v2.0.3 (sherpa-onnx/java-api,
// Copyright Xiaomi Corporation, Apache License 2.0, https://github.com/k2-fsa/sherpa-onnx).

package com.k2fsa.sherpa.onnx;

public class LibraryLoader {
    private static volatile boolean isLoaded = false;

    static synchronized void loadLibrary() {
        if (!isLoaded) {
            System.loadLibrary("sherpa-onnx-jni");
            isLoaded = true;
        }
    }

    static void maybeLoad() {
        loadLibrary();
    }
}
