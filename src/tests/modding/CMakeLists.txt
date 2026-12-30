find_package(GTest CONFIG REQUIRED)

add_executable(pvz_mod_tests
	test_smoke.cpp
	${PROJECT_SOURCE_DIR}/src/Modding/ModCoreStub.cpp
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
