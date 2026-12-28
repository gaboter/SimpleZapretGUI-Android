ENGINE_PATH := $(call my-dir)

include $(CLEAR_VARS)
LOCAL_PATH := $(ENGINE_PATH)/byedpi
LOCAL_MODULE := ciadpi
LOCAL_SRC_FILES := packets.c main.c conev.c proxy.c desync.c mpool.c extend.c
LOCAL_C_INCLUDES := $(LOCAL_PATH)
LOCAL_CFLAGS := -std=c99 -O2 -D_DEFAULT_SOURCE -Wall -Wno-unused -Wno-unused-parameter
LOCAL_LDFLAGS := -Wl,-z,max-page-size=16384
include $(BUILD_EXECUTABLE)

include $(ENGINE_PATH)/hev/Android.mk
