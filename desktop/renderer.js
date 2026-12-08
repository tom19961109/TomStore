const catalog = document.querySelector('#catalog');
const status = document.querySelector('#status');
const refresh = document.querySelector('#refresh');
const tabs = [...document.querySelectorAll('[data-category]')];
let category = 'desktop';
let entries = [];
let loading = false;
let saving = false;

function node(tag, text, className) {
  const element = document.createElement(tag);
  if (text) element.textContent = text;
  if (className) element.className = className;
  return element;
}

function render() {
  catalog.replaceChildren();
  document.querySelector('#platform-note').hidden = category !== 'android';
  for (const tab of tabs) tab.setAttribute('aria-pressed', String(tab.dataset.category === category));
  const visible = entries.filter(item => item.category === category);
  if (!visible.length && !loading) catalog.append(node('p', '目前沒有作品。', 'empty'));
  for (const item of visible) {
    const card = node('article', '', 'card');
    const head = node('div', '', 'card-top');
    const initials = node('span', (item.app.replace(/^Tom/, '') || item.app).slice(0, 2).toUpperCase(), 'initials');
    initials.setAttribute('aria-hidden', 'true');
    const title = node('div');
    title.append(node('h2', item.app), node('p', item.platform));
    head.append(initials, title);
    const footer = node('div', '', 'card-footer');
    footer.append(node('span', '版本 ' + item.version));
    if (item.category !== 'android') {
      const button = node('button', '下載', 'download');
      button.type = 'button';
      button.setAttribute('aria-label', '下載 ' + item.app);
      button.disabled = saving;
      button.addEventListener('click', () => download(item));
      footer.append(button);
    }
    card.append(head, footer);
    catalog.append(card);
  }
}

function compareVersions(a, b) {
  const version = b.split('.').map(Number);
  for (const [i, part] of a.split('.').map(Number).entries()) {
    if (part !== version[i]) return part - version[i];
  }
  return 0;
}

async function refreshCatalog() {
  if (loading) return;
  loading = true;
  refresh.disabled = true;
  status.textContent = '正在讀取作品清單…';
  try {
    const catalogData = await window.tomStore.refresh();
    entries = catalogData.entries;
    const newest = entries.filter(item => item.category === 'desktop' && item.app === 'TomStore')
      .sort((a, b) => compareVersions(b.version, a.version))[0];
    document.querySelector('#version').textContent = 'Windows ' + catalogData.version;
    status.textContent = newest && compareVersions(newest.version, catalogData.version) > 0
      ? 'TomStore 可更新至 ' + newest.version + '，請在桌面應用程式下載。'
      : newest ? 'TomStore 已是最新版。' : '';
  } catch {
    status.textContent = '讀取失敗，請確認網路後再試。';
  } finally {
    loading = false;
    refresh.disabled = false;
    render();
  }
}

async function download(item) {
  if (saving) return;
  saving = true;
  render();
  status.textContent = '正在下載並核對 ' + item.app + '…';
  try {
    const filename = await window.tomStore.download(item.id);
    status.textContent = filename ? '已下載 ' + filename + '，請在檔案總管開啟。' : '';
  } catch {
    status.textContent = '無法儲存或驗證檔案，請選擇其他檔名，或稍後重試。';
  } finally {
    saving = false;
    render();
  }
}

for (const tab of tabs) tab.addEventListener('click', () => {
  category = tab.dataset.category;
  render();
});
refresh.addEventListener('click', refreshCatalog);
refreshCatalog();
