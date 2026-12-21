cmake_minimum_required(VERSION 3.10)
project(m1ce C)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

if(NOT CMAKE_BUILD_TYPE)
    set(CMAKE_BUILD_TYPE Release)
endif()

add_compile_options(-Wall -Wextra)

set(M1CE_CORE_SRC
    src/m1ce_card.c
    src/m1ce_crypto.c
    src/m1ce_nci.c
    vendor/crapto1/crypto1.c)

set(M1CE_INCLUDES
    ${CMAKE_CURRENT_SOURCE_DIR}/include
    ${CMAKE_CURRENT_SOURCE_DIR}/vendor/crapto1)

if(ANDROID)
    # libm1ce.so：供 com.m1ce.M1ceCard 加载
    add_library(m1ce SHARED ${M1CE_CORE_SRC} jni/m1ce_jni.c)
    target_include_directories(m1ce PRIVATE ${M1CE_INCLUDES})
    find_library(LOG_LIB log)
    if(LOG_LIB)
        target_link_libraries(m1ce ${LOG_LIB})
    endif()
else()
    # 宿主侧：静态库 + 两个自检程序
    add_library(m1ce_core STATIC ${M1CE_CORE_SRC})
    target_include_directories(m1ce_core PUBLIC ${M1CE_INCLUDES})

    add_executable(m1ce_selftest selftest/m1ce_selftest.c)
    target_link_libraries(m1ce_selftest m1ce_core)

    add_executable(m1ce_nci_test selftest/m1ce_nci_test.c)
    target_link_libraries(m1ce_nci_test m1ce_core)

    enable_testing()
    add_test(NAME core COMMAND m1ce_selftest)
    add_test(NAME nci COMMAND m1ce_nci_test)
endif()
