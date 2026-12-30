cmake_minimum_required(VERSION 3.22.1)

project("nexv1")

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED true)

# Configure llama.cpp flags before adding
set(LLAMA_BUILD_COMMON ON CACHE INTERNAL "")
set(LLAMA_BUILD_EXAMPLES OFF CACHE INTERNAL "")
set(LLAMA_BUILD_TESTS OFF CACHE INTERNAL "")
set(LLAMA_BUILD_SERVER OFF CACHE INTERNAL "")
set(LLAMA_BUILD_MTMD ON CACHE INTERNAL "")
set(GGML_OPENMP ON CACHE INTERNAL "")

# Reuse a single persistent local llama.cpp checkout outside app/.cxx so
# Gradle/AGP upgrades never trigger a fresh ~680 MB re-clone.
set(LLAMA_CPP_PINNED_COMMIT "434ddbbc0e30522e897670681e503b797c12b7c1")
set(LLAMA_CPP_DIR "${CMAKE_CURRENT_SOURCE_DIR}/third_party/llama.cpp" CACHE PATH "Path to persistent llama.cpp checkout")

if(EXISTS "${LLAMA_CPP_DIR}/CMakeLists.txt")
    message(STATUS "Using existing local llama.cpp at ${LLAMA_CPP_DIR}")
    set(llama_cpp_SOURCE_DIR "${LLAMA_CPP_DIR}")
    add_subdirectory("${llama_cpp_SOURCE_DIR}" "${CMAKE_BINARY_DIR}/llama_cpp-build")
else()
    message(STATUS "Local llama.cpp not found; cloning pinned commit into ${LLAMA_CPP_DIR}")
    include(FetchContent)
    set(FETCHCONTENT_UPDATES_DISCONNECTED ON CACHE BOOL "" FORCE)
    FetchContent_Declare(
        llama_cpp
        SOURCE_DIR     "${LLAMA_CPP_DIR}"
        GIT_REPOSITORY https://github.com/ggerganov/llama.cpp.git
        GIT_TAG        ${LLAMA_CPP_PINNED_COMMIT}
        GIT_CONFIG     core.longpaths=true
    )
    FetchContent_MakeAvailable(llama_cpp)
endif()

add_library(
    nexv1
    SHARED
    native-lib.cpp
)

# Use the source directory from FetchContent
target_include_directories(
    nexv1
    PRIVATE
    ${llama_cpp_SOURCE_DIR}
    ${llama_cpp_SOURCE_DIR}/common
    ${llama_cpp_SOURCE_DIR}/include
    ${llama_cpp_SOURCE_DIR}/ggml/include
    ${llama_cpp_SOURCE_DIR}/tools/mtmd
)

find_library(
    log-lib
    log
)

# OpenMP support
find_package(OpenMP)
if(OpenMP_CXX_FOUND)
    set(OPENMP_LIBRARIES OpenMP::OpenMP_CXX)
endif()

target_link_libraries(
    nexv1
    llama
    llama-common
    mtmd
    ${log-lib}
    ${OPENMP_LIBRARIES}
)
