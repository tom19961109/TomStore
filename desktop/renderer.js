const catalog = document.querySelector('#catalog');
const status = document.querySelector('#status');
const refresh = document.querySelector('#refresh');
const channels = document.querySelector('#channels');
const versions = document.querySelector('#versions');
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
  document.querySelector('#platform-note').hidden = category !== 'android' && category !== 'all';
  for (const tab of tabs) tab.setAttribute('aria-pressed', String(tab.dataset.category === category));
  const channel = channels.value;
  const visible = entries.filter(item => (category === 'all' || item.category === category)
    && (channel === 'all' || channel === item.channel)
    && (versions.value === 'all' || (channel === 'all' ? item.latest : item.latestInChannel)));
  if (!visible.length && !loading) catalog.append(node('p', '目前沒有作品。', 'empty'));
  for (const item of visible) {
    const card = node('article', '', 'card');
    const head = node('div', '', 'card-top');
    const initials = node('span', (item.app.replace(/^Tom/, '') || item.app).slice(0, 2).toUpperCase(), 'initials');
    initials.setAttribute('aria-hidden', 'true');
    const title = node('div');
    const releaseChannel = item.channel === 'development' ? '開發版本' : '穩定版本';
    const platform = channel === 'all' ? item.platform + ' · ' + releaseChannel : item.platform;
    title.append(node('h2', item.app), node('p', platform));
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

function showCatalog(data) {
  entries = data.entries;
  document.querySelector('#version').textContent = 'Windows ' + data.version;
  status.textContent = data.update
    ? 'TomStore 可更新至 ' + data.update + '，請在桌面應用程式下載。'
    : data.hasTomStore ? 'TomStore 已是最新版。' : '';
}

async function refreshCatalog(automatic) {
  if (loading) return;
  loading = true;
  refresh.disabled = true;
  if (!automatic) status.textContent = '正在讀取作品清單…';
  try {
    const data = await window.tomStore.refresh(automatic);
    if (data) showCatalog(data);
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
channels.addEventListener('change', render);
versions.addEventListener('change', render);
refresh.addEventListener('click', () => refreshCatalog(false));
window.tomStore.onOpened(() => refreshCatalog(true));
async function openCatalog() {
  refresh.disabled = true;
  try {
    showCatalog(await window.tomStore.load());
    render();
  } catch {
    status.textContent = '無法讀取上次儲存的作品清單。';
  }
  await refreshCatalog(true);
}
openCatalog();
