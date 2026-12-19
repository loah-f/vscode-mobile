cmake_minimum_required(VERSION 3.22.1)
project(vscode_mobile_pty_probe C)

add_library(vscode_pty_probe SHARED pty_probe.c pty_session.c)

find_library(log_lib log)
target_link_libraries(vscode_pty_probe PRIVATE ${log_lib})
target_compile_features(vscode_pty_probe PRIVATE c_std_11)
target_compile_options(vscode_pty_probe PRIVATE -Wall -Wextra -Werror)
