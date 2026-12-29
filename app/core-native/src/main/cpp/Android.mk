LOCAL_PATH := $(call my-dir)
include $(CLEAR_VARS)
LOCAL_MODULE := packageddb
LOCAL_SRC_FILES := packaged_db.c
LOCAL_C_INCLUDES := $(LOCAL_PATH)/sqlite
LOCAL_CFLAGS := -Os -Wall -Wextra -Werror -fvisibility=hidden
LOCAL_LDFLAGS := -Wl,-z,max-page-size=16384 -Wl,--build-id=none
include $(BUILD_SHARED_LIBRARY)
