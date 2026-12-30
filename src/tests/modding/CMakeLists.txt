find_package(GTest CONFIG REQUIRED)

add_executable(pvz_mod_tests
	test_smoke.cpp
	test_vfs.cpp
	test_resolver.cpp
	test_registry.cpp
	test_lua_sandbox.cpp
	test_content_patcher.cpp
	test_save_v4_mod.cpp
	${PROJECT_SOURCE_DIR}/src/Modding/ModLogger.cpp
	${PROJECT_SOURCE_DIR}/src/Modding/ModResolver.cpp
	${PROJECT_SOURCE_DIR}/src/Modding/ZipReader.cpp
	${PROJECT_SOURCE_DIR}/src/Modding/ModVfs.cpp
	${PROJECT_SOURCE_DIR}/src/Modding/ImagePatcher.cpp
	${PROJECT_SOURCE_DIR}/src/Modding/ModRegistry.cpp
	${PROJECT_SOURCE_DIR}/src/Modding/StatusEffectEngine.cpp
	${PROJECT_SOURCE_DIR}/src/Modding/EventBus.cpp
	${PROJECT_SOURCE_DIR}/src/Modding/ModConsole.cpp
	${PROJECT_SOURCE_DIR}/src/Modding/ContentPatcher.cpp
	${PROJECT_SOURCE_DIR}/src/Modding/LuaRuntime.cpp
	${PROJECT_SOURCE_DIR}/src/Modding/ModSaveSerializer.cpp
	${PROJECT_SOURCE_DIR}/src/Modding/ModEngine.cpp
)

target_include_directories(pvz_mod_tests PRIVATE
	${PROJECT_SOURCE_DIR}/src
	${PROJECT_SOURCE_DIR}/src/SexyAppFramework
	${LUA_INCLUDE_DIR}
)

target_compile_definitions(pvz_mod_tests PRIVATE
	PVZP_MODDING
	PVZP_MODDING_HEADLESS_TEST
)

target_compile_features(pvz_mod_tests PRIVATE cxx_std_20)
set_target_properties(pvz_mod_tests PROPERTIES CXX_EXTENSIONS OFF)

target_link_libraries(pvz_mod_tests PRIVATE
	GTest::gtest_main
	${LUA_LIBRARIES}
	sol2::sol2
	nlohmann_json::nlohmann_json
	ZLIB::ZLIB
	PNG::PNG
	Threads::Threads
)

include(GoogleTest)
gtest_discover_tests(pvz_mod_tests)
