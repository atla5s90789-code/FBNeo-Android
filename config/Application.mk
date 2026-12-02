APP_STL := c++_static
APP_ABI := arm64-v8a
APP_PLATFORM := android-24
APP_OPTIM := release
# the common budget phones (Snapdragon 4xx/6xx) have in-order Cortex-A53 cores; still runs on any arm64
APP_CFLAGS += -O3 -mtune=cortex-a53
APP_CPPFLAGS += -O3 -mtune=cortex-a53
