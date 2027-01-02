LOCAL_PATH := $(call my-dir)
include $(CLEAR_VARS)
LOCAL_MODULE := packageddb
LOCAL_SRC_FILES := packaged_db.c
LOCAL_C_INCLUDES := $(LOCAL_PATH)/sqlite
LOCAL_CFLAGS := -Os -Wall -Wextra -Werror -fvisibility=hidden
LOCAL_LDFLAGS := -Wl,-z,max-page-size=16384 -Wl,--build-id=none
include $(BUILD_SHARED_LIBRARY)

# The pronunciation scorer (ARCH-215); its sources are shared with the iOS build.
include $(CLEAR_VARS)
LOCAL_MODULE := pronunciation
SCORER := ../../../../recognition/src/nativeInterop/pronunciation
LOCAL_SRC_FILES := $(SCORER)/scorer.cpp $(SCORER)/jni.cpp
LOCAL_CPPFLAGS := -O3 -ffast-math -std=c++17 -Wall -Wextra -Werror -fvisibility=hidden
LOCAL_LDFLAGS := -Wl,-z,max-page-size=16384 -Wl,--build-id=none
include $(BUILD_SHARED_LIBRARY)
