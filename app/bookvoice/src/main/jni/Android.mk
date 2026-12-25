LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)
LOCAL_MODULE := neutts
LOCAL_SRC_FILES := ../../../libs/$(TARGET_ARCH_ABI)/libneutts.so
LOCAL_EXPORT_C_INCLUDES := $(LOCAL_PATH)/../../../libs/include
include $(PREBUILT_SHARED_LIBRARY)

include $(CLEAR_VARS)
LOCAL_MODULE := szdict_bookvoice
LOCAL_SRC_FILES := bookvoice.cpp
LOCAL_CPPFLAGS := -std=c++17 -fvisibility=hidden
LOCAL_LDFLAGS := -Wl,-z,max-page-size=16384
LOCAL_SHARED_LIBRARIES := neutts
include $(BUILD_SHARED_LIBRARY)
