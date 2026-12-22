/* hello-addon — T001 验证件：证明 engine/prebuilts 里的 include/node 头
 * 与 libnode.so 同源（同一份 Node 源码构建产物）。
 *
 * 编译（arm64-v8a，构建机上静态验证）：
 *   aarch64-linux-android26-clang -shared -fPIC -I<include/node> \
 *       -I<ndk sysroot> addon.c -o libhelloaddon.so \
 *       -L<libnode dir> -l:libnode.so
 *
 * 设备侧（后续 S-2 spike 有真机/模拟器时）：
 *   dlopen("libhelloaddon.so") + dlsym("hello") 调一次，打印 "hello from node 24"。
 */
#define NAPI_VERSION 8
#include <node_api.h>
#include <string.h>

napi_value Hello(napi_env env, napi_callback_info info) {
  napi_value msg;
  const char *text = "hello from node 24 (libnode T001)";
  size_t len = strlen(text);
  napi_create_string_utf8(env, text, len, &msg);
  return msg;
}

napi_value Init(napi_env env, napi_value exports) {
  napi_value fn;
  napi_create_function(env, NULL, 0, Hello, NULL, &fn);
  napi_set_named_property(env, exports, "hello", fn);
  return exports;
}

NAPI_MODULE(NODE_GYP_MODULE_NAME, Init)
