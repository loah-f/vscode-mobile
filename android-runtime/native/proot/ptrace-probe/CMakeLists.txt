cmake_minimum_required(VERSION 3.22.1)
project(vscode_mobile_ptrace_probes LANGUAGES C)

if(NOT ANDROID)
  message(FATAL_ERROR "Configure with the Android NDK toolchain.")
endif()

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)
set(CMAKE_C_EXTENSIONS ON)

add_executable(ptrace_probe ptrace_probe.c)
add_executable(process_tree_probe process_tree_probe.c)
add_executable(clone_thread_probe clone_thread_probe.c)
add_executable(seccomp_probe seccomp_probe.c)

foreach(target ptrace_probe process_tree_probe clone_thread_probe seccomp_probe)
  target_compile_options(${target} PRIVATE -Wall -Wextra -Werror -O2)
endforeach()
