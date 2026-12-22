/* hello-addon — T001 N-API 同源验证探针。
 *
 * 用 engine/prebuilts/<abi>/include/node 的头交叉编译（NDK clang），
 * 与 libnode.so 同源校验：链接期所有 node_api_* 符号必须由 libnode.so
 * 提供（NAPI_MODULE 注册表依赖它）。产物是 arm64-v8a 的 .so，
 * 真机 dlopen 验证在 S-1/M1 阶段做（Windows 构建机不能执行 Android 产物）。
 */
#include <node_api.h>
#include <stdio.h>

/* Standalone cross-compile has no node-gyp predefines. */
#ifndef NODE_GYP_MODULE_NAME
#define NODE_GYP_MODULE_NAME "hello-addon"
#endif
#define NAPI_CALL(env, stmt)                                              \
  do {                                                                     \
    if ((stmt) != napi_ok) return NULL;                                   \
  } while (0)

static napi_value Hello(napi_env env, napi_callback_info info) {
  napi_value world;
  NAPI_CALL(env, napi_create_string_utf8(env, "world", NAPI_AUTO_LENGTH, &world));
  return world;
}

static napi_value Version(napi_env env, napi_callback_info info) {
  int32_t major = 0, minor = 0, patch = 0;
  NAPI_CALL(env, napi_get_version(env, &major));
  (void)minor; (void)patch;
  char buf[64];
  snprintf(buf, sizeof(buf), "napi %d", major);
  napi_value out;
  NAPI_CALL(env, napi_create_string_utf8(env, buf, NAPI_AUTO_LENGTH, &out));
  return out;
}

static napi_value Init(napi_env env, napi_value exports) {
  napi_value fn;
  NAPI_CALL(env, napi_create_function(env, "hello", NAPI_AUTO_LENGTH, Hello, NULL, &fn));
  napi_set_named_property(env, exports, "hello", fn);
  NAPI_CALL(env, napi_create_function(env, "version", NAPI_AUTO_LENGTH, Version, NULL, &fn));
  napi_set_named_property(env, exports, "version", fn);
  return exports;
}

NAPI_MODULE(NODE_GYP_MODULE_NAME, Init)
