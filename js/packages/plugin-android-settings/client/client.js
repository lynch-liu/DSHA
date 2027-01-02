/**
 * @dsh-android/plugin-android-settings — browser half of the FR-SET-4 (M4) plugin.
 *
 * Built by hand into the __ModuleLoader__ factory shape (same contract as the
 * dshmarket community plugin): a self-contained CommonJS factory that closes
 * over its own module object, so the host's lazy loader can start it without a
 * bundler. The only external is the loader module table's react entry; unlike
 * dshmarket we deliberately depend on NO host ui-primitives, so the section
 * renders on older hosts too (no REQUIRED_PRIMITIVES guard needed).
 *
 * Registers one `settings.section` entry — an Android device block: read-only
 * status (facts the host half injects via the `__DSH_DSHA_DEVICE__` global)
 * plus one button that jumps to the `dshdroid://settings` deep link, which the
 * shell's WebViewClient routes to the native SettingsActivity (t13 landing).
 * Disabling the plugin (removing its profile insert) makes the entry vanish;
 * dsh's own settings stay untouched.
 */
window.__ModuleLoader__.load({
  id: '@dsh-android/plugin-android-settings',
  factory: function (require) {
    var module = { exports: {} }
    var __dirname = '.'
    var react = require('react')
    module.exports = (function (exports) {
      'use strict'

      var NS = 'android-settings'

      /** Deep link the section's button jumps to (shell SettingsActivity landing). */
      var DEEP_LINK = 'dshdroid://settings'

      /** Facts the host half injects per rendered page (index-inject global row). */
      var DEVICE_KEY = '__DSH_DSHA_DEVICE__'

      /** Inline dictionaries (locale/*.json mirrored here; the bundle must be
       * self-contained — the package.json exports the same files for tooling). */
      var LOCALE = {
        zh: {
          nav: 'Android 设备',
          statusTitle: '设备状态',
          engine: '引擎版本',
          plugin: '区块插件',
          openNative: '打开原生设置',
          openNativeHint: '打开壳的原生设置页（权限、Shizuku、LAN 访问、开机自启）。',
          deepLink: 'dshdroid://settings'
        },
        en: {
          nav: 'Android device',
          statusTitle: 'Device status',
          engine: 'Engine version',
          plugin: 'Section plugin',
          openNative: 'Open native settings',
          openNativeHint: 'Opens the shell\'s native settings page (permissions, Shizuku, LAN access, boot autostart).',
          deepLink: 'dshdroid://settings'
        },
        ja: {
          nav: 'Android デバイス',
          statusTitle: 'デバイス状態',
          engine: 'エンジンバージョン',
          plugin: 'セクションプラグイン',
          openNative: 'ネイティブ設定を開く',
          openNativeHint: 'シェルのネイティブ設定ページを開きます（権限、Shizuku、LAN アクセス、ブート自動起動）。',
          deepLink: 'dshdroid://settings'
        },
        ru: {
          nav: 'Устройство Android',
          statusTitle: 'Состояние устройства',
          engine: 'Версия движка',
          plugin: 'Плагин раздела',
          openNative: 'Открыть системные настройки',
          openNativeHint: 'Открывает страницу системных настроек оболочки (разрешения, Shizuku, доступ по LAN, автозапуск).',
          deepLink: 'dshdroid://settings'
        }
      }

      var name = 'android-settings'
      var inject = ['slots', 'locale']

      /** Clean card styles aligned with DSH's dark UI palette & spacing grid. */
      var SECTION_STYLES = {
        section: {
          display: 'flex', flexDirection: 'column', gap: '10px',
          padding: '14px 16px', borderRadius: '12px',
          background: 'rgba(255, 255, 255, 0.03)',
          border: '1px solid rgba(255, 255, 255, 0.12)'
        },
        title: { fontWeight: 600, fontSize: '14px', lineHeight: '20px', color: '#F9FAFB', marginBottom: '2px' },
        row: { display: 'flex', alignItems: 'center', justifyContent: 'space-between', minHeight: '24px', fontSize: '13px', gap: '12px' },
        k: { color: '#ADB2B8' },
        v: { color: '#F9FAFB', fontWeight: 500, fontVariantNumeric: 'tabular-nums' },
        button: {
          alignSelf: 'flex-start', marginTop: '4px', padding: '8px 14px',
          fontSize: '13px', fontWeight: 600, lineHeight: '18px',
          background: '#7AAAFF', color: '#0F1115', border: 'none',
          borderRadius: '8px', cursor: 'pointer'
        },
        hint: { fontSize: '12px', lineHeight: '18px', color: '#81858C' }
      }

      /** Facts the host half injects per rendered page (index-inject global row). */
      function deviceFacts() {
        var g = typeof globalThis !== 'undefined' ? globalThis : {}
        var row = g[DEVICE_KEY]
        return row && typeof row === 'object' ? row : null
      }

      /** Navigate to the shell deep link. The WebViewClient intercepts the
       * dshdroid:// scheme and routes it to SettingsActivity; the try/catch
       * keeps non-WebView contexts honest instead of swallowing the failure. */
      function jumpToNative() {
        try {
          window.location.href = DEEP_LINK
        } catch (error) {
          console.warn('[android-settings] deep link jump failed: ' + error)
        }
      }

      /** The section body: read-only status rows + the native-settings jump. */
      function AndroidSettingsSection(props) {
        var t = props.t
        var facts = deviceFacts()
        var status = (facts && facts.engine) || 'unknown'
        var children = [
          react.createElement('div', { key: 'title', style: SECTION_STYLES.title }, t('statusTitle')),
          react.createElement('div', { key: 'engine', style: SECTION_STYLES.row }, [
            react.createElement('span', { key: 'k', style: SECTION_STYLES.k }, t('engine')),
            react.createElement('span', { key: 'v', style: SECTION_STYLES.v }, String(status))
          ]),
          react.createElement('div', { key: 'plugin', style: SECTION_STYLES.row }, [
            react.createElement('span', { key: 'k', style: SECTION_STYLES.k }, t('plugin')),
            react.createElement('span', { key: 'v', style: SECTION_STYLES.v }, (facts && facts.plugin) || 'android-settings')
          ]),
          react.createElement('button', {
            key: 'open', style: SECTION_STYLES.button, onClick: jumpToNative, type: 'button'
          }, t('openNative')),
          react.createElement('div', { key: 'hint', style: SECTION_STYLES.hint },
            t('openNativeHint') + ' (' + t('deepLink') + ')')
        ]
        return react.createElement('div', { style: SECTION_STYLES.section }, children)
      }

      function apply(ctx) {
        ctx.effect(function () {
          return ctx.locale.register(NS, {
            zh: LOCALE.zh, en: LOCALE.en, ja: LOCALE.ja, ru: LOCALE.ru
          })
        }, 'android-settings: dictionaries')
        var t = ctx.locale.bind(NS)
        ctx.slots.inject('settings.section', function () {
          return ctx.slots.register({
            name: 'settings.section',
            id: 'android-settings',
            order: 90,
            label: function () { return t('nav') },
            locale: NS,
            inject: function () { return { t: t } }
          }, AndroidSettingsSection)
        })
      }

      exports.apply = apply
      exports.inject = inject
      exports.name = name
      return module.exports
    })(module.exports)
    return module.exports
  }
})
