(enabled, background, opacity = 100, backdrop, width) => {
  if (window !== window.top || location.origin !== 'https://weread.qq.com') return;
  const key = '__readingPaneAppearance';
  const previous = window[key];
  if (!enabled || !location.pathname.startsWith('/web/reader/')) {
    if (previous) {
      previous.dispose();
      delete window[key];
    }
    return;
  }
  if (previous) {
    previous.setAppearance(background, opacity, backdrop, width);
    return;
  }

  const surfaceAttribute = 'data-reading-pane-document-surface';
  const articleSelector = '.renderTargetContainer';
  const sheet = new CSSStyleSheet();
  sheet.replaceSync(`
    :root {}

    html {
      background-color: var(--reading-pane-backdrop, Canvas) !important;
    }

    body {
      opacity: var(--reading-pane-opacity, 1) !important;
    }

    body, body :has(.renderTargetContainer), .renderTargetContainer, .wr_canvasContainer {
      background-color: var(--reading-pane-background, var(--reading-pane-paper, Canvas)) !important;
    }

    [${surfaceAttribute}] {
      translate: var(--reading-pane-shift, 0px) 0 !important;
    }

    @media (hover: hover) and (pointer: fine) {
      body:has(.renderTargetContainer) :is(.readerTopBar, .readerControls):not(:has(.renderTargetContainer)) {
        opacity: 0;
      }

      body:has(.renderTargetContainer) :is(.readerTopBar, .readerControls):is(:hover, :focus-within) {
        opacity: 1;
      }
    }
  `);
  const variables = sheet.cssRules[0].style;
  const widthRule = sheet.cssRules[sheet.insertRule(
    '.readerContent .app_content:has(.renderTargetContainer) {}', sheet.cssRules.length
  )].style;
  let frame = 0;
  let article;
  let surface;
  let installed = false;
  let maxWidth = '';

  function setAppearance(color, alpha, editorColor, widthMode) {
    for (const [name, value] of [['--reading-pane-background', color], ['--reading-pane-backdrop', editorColor]]) {
      if (/^#[\da-f]{6}$/i.test(value || '')) variables.setProperty(name, value);
      else variables.removeProperty(name);
    }
    const opacity = Number.isFinite(alpha) ? Math.max(0, Math.min(100, alpha)) / 100 : 1;
    // 章节文本和图片一起与 IDEA 编辑器底色合成。
    variables.setProperty('--reading-pane-opacity', String(opacity));
    const nextWidth = widthMode === 'WIDE' ? '1440px' :
      widthMode === 'FIT' ? 'max(1000px, calc(100% - 48px))' : '';
    if (nextWidth === maxWidth) return;
    maxWidth = nextWidth;
    if (maxWidth) widthRule.setProperty('max-width', maxWidth, 'important');
    else widthRule.removeProperty('max-width');
    if (installed) notifyReaderResize();
  }

  // 让微信读书使用真实容器宽度重新排版和绘制 Canvas。
  function notifyReaderResize() {
    window.dispatchEvent(new Event('resize'));
  }

  function update() {
    frame = 0;
    const current = document.querySelector(articleSelector);
    if (article !== current) {
      resize.disconnect();
      article = current;
      if (article) resize.observe(article);
    }
    surface?.removeAttribute(surfaceAttribute);
    surface = undefined;
    if (!article) return;

    if (!installed) {
      // 沿用阅读页的浅色或深色底色，铺满编辑区。
      for (let node = article; node; node = node.parentElement) {
        const color = getComputedStyle(node).backgroundColor;
        if (color && color !== 'transparent' && color !== 'rgba(0, 0, 0, 0)') {
          variables.setProperty('--reading-pane-paper', color);
          break;
        }
      }
      document.adoptedStyleSheets = [...document.adoptedStyleSheets, sheet];
      installed = true;
      if (maxWidth) notifyReaderResize();
    }

    const viewport = document.documentElement.clientWidth;
    const bounds = article.getBoundingClientRect();
    if (bounds.width <= 0 || bounds.left < 64 || bounds.right > viewport + 1) return;
    for (let node = article; node && node !== document.body; node = node.parentElement) {
      const rect = node.getBoundingClientRect();
      if (rect.left < 24 || rect.right > viewport + 1 || rect.width >= viewport - 48) break;
      if (Math.abs((rect.left + rect.right) / 2 - viewport / 2) <= 32 &&
          getComputedStyle(node).translate === 'none') surface = node;
    }
    if (!surface) return;
    // 平移正文和它的容器，保留原有宽度、行高、纵向滚动和图文布局。
    const shift = Math.floor(Math.min(bounds.left - 64, surface.getBoundingClientRect().left - 24));
    variables.setProperty('--reading-pane-shift', `-${shift}px`);
    surface.setAttribute(surfaceAttribute, '');
  }

  function schedule() {
    if (!frame) frame = requestAnimationFrame(update);
  }

  const resize = new ResizeObserver(schedule);
  const mutations = new MutationObserver(() => {
    if (!article?.isConnected || !surface?.isConnected) {
      if (document.querySelector(articleSelector) !== article || (surface && !surface.isConnected)) schedule();
    }
  });
  mutations.observe(document, { childList: true, subtree: true });
  window.addEventListener('resize', schedule);
  window[key] = {
    setAppearance,
    dispose() {
      cancelAnimationFrame(frame);
      resize.disconnect();
      mutations.disconnect();
      window.removeEventListener('resize', schedule);
      surface?.removeAttribute(surfaceAttribute);
      document.adoptedStyleSheets = document.adoptedStyleSheets.filter(item => item !== sheet);
      if (installed && maxWidth) notifyReaderResize();
    },
  };
  setAppearance(background, opacity, backdrop, width);
  update();
}
