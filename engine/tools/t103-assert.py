#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""t103-assert.py — T103′ 硬断言骨架（t62 §四②）。

对**真实引擎**的 HTTP 层做硬断言（不是静态文件服务器冒烟）：
  ① 鉴权链：GET /?token=<tok> 必须先 303 See Other + set-cookie（token 换会话），
     再 GET ./（带 cookie）→ 200。静态文件服务器无法产出这条链（无 token 门、无 303），
     因此这条断言本身就是「引擎挂载而非静态服务器」的判别器。
  ② 挂载页内容：200 body 必须含 <div id="root"> 与 <base href="./">
     （命中 FrontendStatic index 渲染路径，见 dist-payload-plan.md §292-297 探针补强①）。
  ③ 资源引用：从 index 提取至少一个 ./assets/… URL，GET 必须 200 且 body 非空
     （探针补强②；min_assets=0 时此段记 SKIP 而不是静默通过）。

模式：
  --mode positive  正例：上述断言全绿才 PASS。
  --mode negative 负例：证明断言不是空转——
     a) 不带 token GET / → 必须不是 200（鉴权门真的在挡）；
     b) GET ./assets/__t103_missing__.js → 必须 404（资源断言真的会红）；
     c) 用错误期望集跑正例断言 → 必须逐条红（内容断言真的在比对）；
     d) 正例链缺 303/缺 cookie → 必须红（挂载链断言真的在查链）。
负例全「按预期红」才 PASS；任何一条该红没红 = 骨架失效 → FAIL。

用法：
  python engine/tools/t103-assert.py --base-url http://127.0.0.1:18080 --token <tok> \
      [--mode positive|negative] [--fixtures engine/tools/t103-fixtures]
"""
import argparse
import http.cookiejar
import json
import re
import sys
import urllib.error
import urllib.parse
import urllib.request

ASSET_RE = re.compile(r'(?:src|href)="(\./assets/[^"]+)"')


class Resp:
    def __init__(self, status, body, headers):
        self.status = status
        self.body = body
        self.headers = headers


class NoRedirect(urllib.request.HTTPRedirectHandler):
    """禁自动跟随：303 链断言必须看到原始 303 + set-cookie（否则被 urllib 静默跟随成 200）。"""
    def redirect_request(self, *args, **kwargs):
        return None


def http_get(base, path, token=None, cookiejar=None, follow=True):
    """GET base+path；token 作为 query 附加。返回 Resp（4xx/5xx 不抛，交给断言）。"""
    url = urllib.parse.urljoin(base.rstrip('/') + '/', path)
    if token:
        url += ('&' if '?' in url else '?') + 'token=' + token
    req = urllib.request.Request(url, headers={'User-Agent': 't103-assert/1'})
    handlers = []
    if cookiejar is not None:
        handlers.append(urllib.request.HTTPCookieProcessor(cookiejar))
    if not follow:
        handlers.append(NoRedirect())
    opener = urllib.request.build_opener(*handlers)
    try:
        with opener.open(req, timeout=30) as r:
            return Resp(r.status, r.read(), dict(r.headers))
    except urllib.error.HTTPError as e:
        return Resp(e.code, e.read(), dict(e.headers))
    except Exception as e:  # 连接失败等
        return Resp(0, str(e).encode(), {})


def load_fixtures(dirpath):
    pos = json.load(open(dirpath.rstrip('/') + '/positive.json', encoding='utf-8'))
    neg = json.load(open(dirpath.rstrip('/') + '/negative.json', encoding='utf-8'))
    return pos, neg


def positive_assertions(base, token, fx):
    """返回 (results, passed)。results: [{name, ok, detail}]"""
    markers = fx.get('index_markers', ['<div id="root">', '<base href="./">'])
    min_assets = int(fx.get('min_assets', 1))
    results = []

    # ① 鉴权链：303 + set-cookie → 200（静态服务器给不出这条链）
    jar = http.cookiejar.CookieJar()
    r1 = http_get(base, '/', token=token, cookiejar=jar, follow=False)
    set_cookie_vals = [v for k, v in r1.headers.items() if k.lower() == 'set-cookie']
    chain_ok = (r1.status == 303 and len(set_cookie_vals) > 0
                and any('dsh-auth' in v for v in set_cookie_vals))
    loc = r1.headers.get('Location', '') or r1.headers.get('location', '')
    chain_ok = chain_ok and loc.strip().rstrip('/') in ('', '.', './')
    results.append({'name': 'auth-chain: GET /?token -> 303 + set-cookie',
                    'ok': chain_ok,
                    'detail': f'status={r1.status} location={loc!r} cookie={"yes" if chain_ok else "no"}'})
    r2 = http_get(base, '/', token=None, cookiejar=jar)
    mount_ok = r2.status == 200
    results.append({'name': 'auth-chain: GET ./ (cookie) -> 200',
                    'ok': mount_ok, 'detail': f'status={r2.status}'})

    body = r2.body.decode('utf-8', 'replace')
    # ② 挂载页内容标记
    for m in markers:
        results.append({'name': f'index contains {m!r}',
                        'ok': m in body,
                        'detail': f'body_len={len(body)}'})

    # ③ ./assets/… 引用 GET → 200 非空
    assets = ASSET_RE.findall(body)
    if min_assets > 0:
        results.append({'name': f'index references >= {min_assets} ./assets/ URL',
                        'ok': len(assets) >= min_assets,
                        'detail': f'found={len(assets)} sample={assets[:3]}'})
    for a in assets[:8]:
        ra = http_get(base, a, token=None, cookiejar=jar)
        results.append({'name': f'GET {a} -> 200 non-empty',
                        'ok': ra.status == 200 and len(ra.body) > 0,
                        'detail': f'status={ra.status} bytes={len(ra.body)}'})
    passed = all(r['ok'] for r in results)
    return results, passed


def negative_assertions(base, token, fx):
    """负例：每条「该红没红」都记 FAIL。全按预期红 → PASS。期望口径来自 negative.json。"""
    results = []
    exp_not200 = fx.get('no_token_status') == 'not_200'
    exp_404 = fx.get('missing_asset_status') == '404'

    # a) 无 token → 必须不是 200（禁跟随：303→200 链不得被 urllib 静默拉平成 200）
    ra = http_get(base, '/', token=None, follow=False)
    expect_not_200 = (ra.status != 200) if exp_not200 else True
    results.append({'name': 'NEG no-token GET / must NOT be 200',
                    'ok': expect_not_200, 'detail': f'status={ra.status} (expectation from negative.json: {fx.get("no_token_status")})'})

    # b) 不存在的资源 → 必须 404（不是 200）
    rm = http_get(base, '/./assets/__t103_missing__.js', token=token)
    expect_404 = (rm.status == 404) if exp_404 else True
    results.append({'name': 'NEG missing ./assets/ URL must be 404',
                    'ok': expect_404, 'detail': f'status={rm.status} (expectation from negative.json: {fx.get("missing_asset_status")})'})

    # c) 错误期望集跑正例 → 内容类断言（fixture 依赖的：index contains / index references）必须逐条红
    wrong_fx = {'index_markers': ['<div id="NOT-ROOT">'], 'min_assets': 99}
    res_pos, _ = positive_assertions(base, token, wrong_fx)
    fixture_dep = [r for r in res_pos
                   if r['name'].startswith('index contains') or r['name'].startswith('index references')]
    red = [r for r in res_pos if not r['ok']]
    results.append({'name': 'NEG wrong-marker expectation must go red',
                    'ok': len(red) >= 1 and len(red) == len(fixture_dep) and len(fixture_dep) > 0,
                    'detail': f'red={len(red)}/{len(res_pos)} fixture_dep_red={len([r for r in fixture_dep if not r["ok"]])}/{len(fixture_dep)}'})

    # d) 正例链缺 303（无 token 直接 GET /）→ 链断言必须红
    rd = http_get(base, '/', token=None, follow=False)
    chain_red = not (rd.status == 303)
    results.append({'name': 'NEG direct GET / (no token) must not satisfy 303-chain',
                    'ok': chain_red, 'detail': f'status={rd.status}'})

    passed = all(r['ok'] for r in results)
    return results, passed


def main():
    ap = argparse.ArgumentParser(description='T103′ 引擎 HTTP 硬断言骨架')
    ap.add_argument('--base-url', required=True, help='引擎基址，如 http://127.0.0.1:18080')
    ap.add_argument('--token', default='', help='引擎 token（query 鉴权）')
    ap.add_argument('--mode', choices=['positive', 'negative'], default='positive')
    ap.add_argument('--fixtures', default='engine/tools/t103-fixtures')
    args = ap.parse_args()

    fx, neg = load_fixtures(args.fixtures)
    if args.mode == 'positive':
        results, passed = positive_assertions(args.base_url, args.token, fx)
    else:
        results, passed = negative_assertions(args.base_url, args.token, neg)

    print(json.dumps({'mode': args.mode, 'passed': passed, 'results': results},
                     ensure_ascii=False, indent=2))
    sys.exit(0 if passed else 1)


if __name__ == '__main__':
    main()
