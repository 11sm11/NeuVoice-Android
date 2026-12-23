APP_ABI := arm64-v8a
APP_PLATFORM := android-26
APP_LDFLAGS += -Wl,-z,max-page-size=16384
APP_CFLAGS += -O2 -Wall -Wextra -Wno-unused-parameter
