cmake_minimum_required(VERSION 3.22)
project(compressit C)

# Petit utilitaire JNI pour lancer l'exécutable FFmpeg (libffmpeg.so) avec des descripteurs hérités.
add_library(compressit SHARED process_spawn.c)
target_compile_options(compressit PRIVATE -Wall -Wextra -Werror)
target_link_options(compressit PRIVATE "-Wl,-z,max-page-size=16384")
