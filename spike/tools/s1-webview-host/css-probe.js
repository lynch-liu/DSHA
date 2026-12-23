/*
 * dsh-css-probe/1.0 — dependency-free, reusable CSS capability probe.
 *
 * Run it inside the WebView page itself:
 *   const result = globalThis.dshCssProbe.run();
 *
 * Method A (direct): CSS.supports(<one complete condition>) for every condition.
 *   Examples: CSS.supports('selector(:has(*))'), CSS.supports('(display: grid)').
 *   Do NOT pass a second argument when the first is a selector()/declaration
 *   condition. CSS.supports('selector(:has(*))', '*') is the wrong overload.
 *
 * Method B (real parser/cascade): inject one @supports block per identical
 *   condition, then read a custom property from getComputedStyle. A direct /
 *   @supports disagreement is reported as an anomaly; it is never silently
 *   turned into a supported/unsupported verdict.
 *
 * Method C (feature-specific behavioural evidence): parse real rules, lay out a
 *   temporary hidden subtree, and read computed styles. @property and @layer
 *   have no selector()/declaration condition that names the at-rule, so their
 *   canonical evidence is CSSOM + observed behaviour, not a guessed
 *   CSS.supports('@property ...') string. Diagnostic at-rule(@property/layer)
 *   results are kept separately and never counted as anomalies when both
 *   methods agree that the condition is unknown.
 *
 * All temporary nodes/styles are removed before returning. The probe changes
 * no persistent DOM, storage, or network state.
 */
(function (global) {
  'use strict'

  const VERSION = 'dsh-css-probe/1.0'
  const EXPECTED = {
    controlIs: true,
    controlUnknownPseudo: false,
    controlGrid: true,
    controlBadValue: false,
  }
  // One complete condition, shared verbatim by both methods.
  // expected is only set for calibration controls, not for the feature under test.
  const CONDITIONS = [
    { id: 'controlIs', label: 'positive control: :is(*)', condition: 'selector(:is(*))', expected: true },
    { id: 'controlUnknownPseudo', label: 'negative control: unknown pseudo', condition: 'selector(:dsh-probe-unknown-pseudo-xyz(*))', expected: false },
    { id: 'controlGrid', label: 'positive control: display:grid', condition: '(display: grid)', expected: true },
    { id: 'controlBadValue', label: 'negative control: invalid value', condition: '(display: dsh-probe-invalid-value)', expected: false },
    { id: 'has', label: ':has() selector', condition: 'selector(:has(*))', expected: null },
    { id: 'nesting', label: 'CSS nesting (&)', condition: 'selector(&)', expected: null },
    { id: 'containerType', label: 'container queries: container-type', condition: '(container-type: inline-size)', expected: null },
    { id: 'cqi', label: 'container query unit cqi', condition: '(width: 10cqi)', expected: null },
    { id: 'textWrapBalance', label: 'text-wrap: balance', condition: '(text-wrap: balance)', expected: null },
    { id: 'dvh', label: 'dynamic viewport unit dvh', condition: '(height: 100dvh)', expected: null },
    { id: 'svh', label: 'small viewport unit svh', condition: '(height: 100svh)', expected: null },
    { id: 'colorMix', label: 'color-mix()', condition: '(color: color-mix(in srgb, red 50%, blue))', expected: null },
    { id: 'round', label: 'CSS round()', condition: '(width: round(nearest, 13px, 4px))', expected: null },
    { id: 'fieldSizing', label: 'field-sizing: content', condition: '(field-sizing: content)', expected: null },
    { id: 'textAutospace', label: 'text-autospace: normal', condition: '(text-autospace: normal)', expected: null },
    // Diagnostic only. The grammar may not know these at-rule argument forms;
    // CSSOM/behaviour below is authoritative for @property and @layer.
    { id: 'diagAtRuleProperty', label: 'diagnostic: CSS.supports at-rule(@property)', condition: 'at-rule(@property)', expected: null },
    { id: 'diagAtRuleLayer', label: 'diagnostic: CSS.supports at-rule(@layer)', condition: 'at-rule(@layer)', expected: null },
  ]

  let sequence = 0
  function uniqueTag() {
    sequence += 1
    return 'dshm' + Date.now().toString(36) + 'x' + sequence
  }

  function runDualMethod() {
    return CONDITIONS.map((entry, index) => {
      const directExpression = 'CSS.supports(' + JSON.stringify(entry.condition) + ')'
      let direct
      let directError = null
      try {
        direct = CSS.supports(entry.condition)
      } catch (error) {
        direct = false
        directError = String(error)
      }
      const tag = uniqueTag() + '-sup' + index
      const style = document.createElement('style')
      const rule = '@supports ' + entry.condition + ' { #' + tag + ' { --dsh-probe-applied: applied; } }'
      style.textContent = rule
      const target = document.createElement('div')
      target.id = tag
      document.head.appendChild(style)
      document.body.appendChild(target)
      let observed = ''
      let atError = null
      try {
        observed = getComputedStyle(target).getPropertyValue('--dsh-probe-applied').trim()
      } catch (error) {
        atError = String(error)
      } finally {
        target.remove()
        style.remove()
      }
      const atSupports = observed === 'applied'
      const agree = direct === atSupports
      const expected = EXPECTED[entry.id]
      return {
        id: entry.id,
        label: entry.label,
        condition: entry.condition,
        directExpression,
        direct,
        directError,
        atRuleExpression: '@supports ' + entry.condition + ' { #<unique-probe> { --dsh-probe-applied: applied; } }',
        atRuleSourceExecuted: rule,
        atSupportsObserved: observed,
        atSupports,
        atError,
        agree,
        anomaly: !agree,
        expected: expected === undefined ? null : expected,
        expectationMet: expected === undefined ? null : direct === expected && atSupports === expected,
      }
    })
  }

  function runLegacyMisuse() {
    // Deliberately wrong two-argument calls kept as an executable anti-example.
    const cases = [
      "CSS.supports('selector(:has(a))', 'a')",
      "CSS.supports('selector(:has(*))', '*')",
      "CSS.supports('selector(&)', 'a')",
    ]
    return cases.map((expression) => {
      let result
      let error = null
      try {
        // eslint-disable-next-line no-eval -- evaluating the documented literal calls verbatim
        result = (0, eval)(expression)
      } catch (caught) {
        result = null
        error = String(caught)
      }
      return { expression, result, error, validUsage: false }
    })
  }

  function runRenderProbe() {
    const t = uniqueTag()
    const p = '--' + t + '-prop-color'
    const reset = t + '-reset'
    const theme = t + '-theme'
    const rules = [
      // Keep the whole subtree laid out but invisible/non-interactive.
      '#' + t + ' { position: absolute; left: 0; top: 0; width: 380px; opacity: 0; pointer-events: none; z-index: -2147483648; }',
      '#' + t + '-has { outline: 2px solid rgb(1, 2, 3); background-color: rgb(1, 2, 3); }',
      '#' + t + '-has:has(> .' + t + '-has-child) { outline-color: rgb(4, 5, 6); }',
      '#' + t + '-has:has(> .' + t + '-has-absent) { background-color: rgb(255, 0, 0); }',
      '#' + t + '-nest { color: rgb(1, 2, 3); }',
      '#' + t + '-nest { & .' + t + '-nest-child { color: rgb(4, 5, 6); } }',
      '#' + t + '-cq { container-type: inline-size; width: 200px; }',
      '#' + t + '-cq .' + t + '-cq-child { color: rgb(7, 8, 9); background-color: rgb(1, 2, 3); }',
      '@container (min-width: 150px) { #' + t + '-cq .' + t + '-cq-child { color: rgb(10, 20, 30); } }',
      '@container (max-width: 150px) { #' + t + '-cq .' + t + '-cq-child { background-color: rgb(255, 0, 0); } }',
      '#' + t + '-cqi { container-type: inline-size; width: 200px; }',
      '#' + t + '-cqi .' + t + '-cqi-child { width: 33px; width: 10cqi; height: 4px; }',
      '#' + t + '-wrap { width: 200px; text-wrap: wrap; text-wrap: balance; }',
      '#' + t + '-dvh { height: 37px; height: 100dvh; }',
      '#' + t + '-svh { height: 37px; height: 100svh; }',
      '#' + t + '-mix { color: rgb(1, 2, 3); color: color-mix(in srgb, red 50%, blue); }',
      '#' + t + '-round { width: 77px; height: 10px; width: round(nearest, 13px, 4px); }',
      '#' + t + '-field { field-sizing: fixed; field-sizing: content; }',
      '#' + t + '-auto { text-autospace: no-autospace; text-autospace: normal; }',
      '@property ' + p + ' { syntax: "<color>"; inherits: false; initial-value: rgb(12, 34, 56); }',
      '#' + t + '-prop { color: var(' + p + '); }',
      '@layer ' + reset + ', ' + theme + ';',
      '@layer ' + reset + ' { #' + t + '-layer { color: rgb(255, 0, 0); } }',
      '@layer ' + theme + ' { #' + t + '-layer { color: rgb(10, 20, 30); } }',
    ]
    const style = document.createElement('style')
    style.textContent = rules.join('\n')
    const wrap = document.createElement('div')
    wrap.id = t
    wrap.innerHTML = [
      '<div id="' + t + '-has"><span class="' + t + '-has-child"></span></div>',
      '<div id="' + t + '-nest"><span class="' + t + '-nest-child">x</span></div>',
      '<div id="' + t + '-cq"><span class="' + t + '-cq-child">x</span></div>',
      '<div id="' + t + '-cqi"><span class="' + t + '-cqi-child">x</span></div>',
      '<div id="' + t + '-wrap">balanced text sample</div>',
      '<div id="' + t + '-dvh">dvh</div>',
      '<div id="' + t + '-svh">svh</div>',
      '<div id="' + t + '-mix">mix</div>',
      '<div id="' + t + '-round">round</div>',
      '<textarea id="' + t + '-field" rows="1"></textarea>',
      '<div id="' + t + '-auto">autospace</div>',
      '<div id="' + t + '-prop">property</div>',
      '<div id="' + t + '-layer">layer</div>',
    ].join('')
    document.head.appendChild(style)
    document.body.appendChild(wrap)
    try {
      const cs = (suffix) => getComputedStyle(document.getElementById(t + '-' + suffix))
      const val = (suffix, prop) => cs(suffix).getPropertyValue(prop).trim()
      const hasColor = val('has', 'outline-color')
      const hasNegativeBackground = val('has', 'background-color')
      const nestingColor = cs('nest').color
      const nestingChildColor = getComputedStyle(wrap.querySelector('.' + t + '-nest-child')).color
      const cqColor = getComputedStyle(wrap.querySelector('.' + t + '-cq-child')).color
      const cqNegativeBackground = getComputedStyle(wrap.querySelector('.' + t + '-cq-child')).backgroundColor
      const cqiWidth = getComputedStyle(wrap.querySelector('.' + t + '-cqi-child')).width
      const textWrap = val('wrap', 'text-wrap')
      const dvhHeight = val('dvh', 'height')
      const svhHeight = val('svh', 'height')
      const colorMix = cs('mix').color
      const roundWidth = val('round', 'width')
      const fieldSizing = val('field', 'field-sizing')
      const textAutospace = val('auto', 'text-autospace')
      const propertyColor = cs('prop').color
      const layerColor = cs('layer').color
      const sheetRules = style.sheet ? Array.from(style.sheet.cssRules) : []
      const ruleTypes = sheetRules.map((rule) => rule.constructor && rule.constructor.name || 'unknown')
      const propertyRuleParsed = ruleTypes.includes('CSSPropertyRule')
      const layerStatementParsed = ruleTypes.includes('CSSLayerStatementRule')
      const layerBlockParsed = ruleTypes.includes('CSSLayerBlockRule')
      return {
        tag: t,
        customPropertyName: p,
        ruleCount: sheetRules.length,
        ruleConstructorNames: ruleTypes,
        probeStyleText: style.textContent,
        has: {
          expected: 'outline-color rgb(4, 5, 6), background-color not rgb(255, 0, 0)',
          positiveComputedOutlineColor: hasColor,
          negativeComputedBackgroundColor: hasNegativeBackground,
          applied: hasColor === 'rgb(4, 5, 6)' && hasNegativeBackground !== 'rgb(255, 0, 0)',
        },
        nesting: {
          expected: 'child color rgb(4, 5, 6)',
          parentComputedColor: nestingColor,
          childComputedColor: nestingChildColor,
          applied: nestingChildColor === 'rgb(4, 5, 6)',
        },
        container: {
          expected: 'container width 200px; child color rgb(10, 20, 30); negative background not red',
          cqiContainerWidth: cs('cq').width,
          childComputedColor: cqColor,
          negativeComputedBackgroundColor: cqNegativeBackground,
          applied: cqColor === 'rgb(10, 20, 30)' && cqNegativeBackground !== 'rgb(255, 0, 0)',
        },
        cqi: {
          expected: '10cqi of a 200px container = 20px',
          childComputedWidth: cqiWidth,
          fallbackWidth: '33px',
          applied: cqiWidth === '20px',
        },
        textWrapBalance: {
          expected: 'computed text-wrap = balance',
          computedTextWrap: textWrap,
          applied: textWrap === 'balance',
        },
        dvh: {
          expected: 'height:100dvh overrides the 37px fallback with a non-zero viewport height',
          fallbackHeight: '37px',
          computedHeight: dvhHeight,
          innerHeight: global.innerHeight,
          applied: dvhHeight !== '37px' && parseFloat(dvhHeight) > 0,
        },
        svh: {
          expected: 'height:100svh overrides the 37px fallback with a non-zero viewport height',
          fallbackHeight: '37px',
          computedHeight: svhHeight,
          innerHeight: global.innerHeight,
          applied: svhHeight !== '37px' && parseFloat(svhHeight) > 0,
        },
        colorMix: {
          expected: 'computed color changes from fallback rgb(1, 2, 3)',
          fallbackColor: 'rgb(1, 2, 3)',
          computedColor: colorMix,
          applied: colorMix !== 'rgb(1, 2, 3)' && colorMix !== '',
        },
        round: {
          expected: 'round(nearest, 13px, 4px) = 12px, overriding 77px fallback',
          fallbackWidth: '77px',
          computedWidth: roundWidth,
          applied: roundWidth === '12px',
        },
        fieldSizing: {
          expected: 'computed field-sizing = content, overriding fixed fallback',
          computedFieldSizing: fieldSizing,
          applied: fieldSizing === 'content',
        },
        textAutospace: {
          expected: 'computed text-autospace = normal, overriding no-autospace fallback',
          computedTextAutospace: textAutospace,
          applied: textAutospace === 'normal',
        },
        property: {
          expected: '@property registers a typed custom property: CSSPropertyRule parsed and rgb(12, 34, 56) initial value applied',
          ruleParsed: propertyRuleParsed,
          computedColor: propertyColor,
          applied: propertyRuleParsed && propertyColor === 'rgb(12, 34, 56)',
        },
        layer: {
          expected: 'later theme layer wins over reset: rgb(10, 20, 30); both layer rule types parsed',
          ruleParsed: layerStatementParsed && layerBlockParsed,
          computedColor: layerColor,
          applied: layerStatementParsed && layerBlockParsed && layerColor === 'rgb(10, 20, 30)',
        },
      }
    } finally {
      wrap.remove()
      style.remove()
    }
  }

  function run() {
    const dual = runDualMethod()
    const legacyMisuse = runLegacyMisuse()
    const render = runRenderProbe()
    const anomalies = dual.filter((entry) => entry.anomaly).map((entry) => entry.id)
    const controls = dual.filter((entry) => entry.expected !== null)
    return {
      schema: 'dsh-css-probe-result/1',
      version: VERSION,
      generatedAt: new Date().toISOString(),
      href: global.location && global.location.href,
      userAgent: navigator.userAgent,
      viewport: { innerWidth: global.innerWidth, innerHeight: global.innerHeight, devicePixelRatio: global.devicePixelRatio },
      methods: {
        A: 'CSS.supports(condition): a single complete condition string',
        B: 'inject @supports <same condition> { #unique { --dsh-probe-applied: applied } }, read getComputedStyle custom property, then remove both nodes',
        C: 'inject real feature CSS + temporary subtree, read getComputedStyle after layout, inspect CSSOM for @property/@layer',
      },
      conditions: dual,
      legacyTwoArgumentMisuse: legacyMisuse,
      render,
      summary: {
        conditionCount: dual.length,
        agreements: dual.filter((entry) => entry.agree).length,
        anomalies,
        controlsPassed: controls.every((entry) => entry.expectationMet === true),
        controlResults: controls.map((entry) => ({ id: entry.id, expected: entry.expected, direct: entry.direct, atSupports: entry.atSupports, passed: entry.expectationMet })),
        probeHealthy: anomalies.length === 0 && controls.every((entry) => entry.expectationMet === true),
      },
    }
  }

  global.dshCssProbe = Object.freeze({ version: VERSION, run, conditions: CONDITIONS.map((entry) => entry.condition) })
})(globalThis)
