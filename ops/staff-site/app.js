const pageUrl = 'https://edge.sky-guide.ru/';
const downloadLink = document.getElementById('download');
const statusTitle = document.getElementById('status-title');
const statusMessage = document.getElementById('status-message');
const checksum = document.getElementById('checksum');
const copyStatus = document.getElementById('copy-status');
const copyButton = document.getElementById('copy-link');
const shareButton = document.getElementById('share-link');

if (navigator.share) shareButton.hidden = false;

copyButton.addEventListener('click', async () => {
  try {
    await navigator.clipboard.writeText(pageUrl);
    copyStatus.textContent = 'Ссылка скопирована.';
  } catch {
    copyStatus.textContent = pageUrl;
  }
});

shareButton.addEventListener('click', async () => {
  try {
    await navigator.share({ title: 'Ядро: приложение для сотрудников', url: pageUrl });
  } catch (error) {
    if (error.name !== 'AbortError') copyStatus.textContent = 'Не удалось открыть меню отправки ссылки.';
  }
});

fetch('/latest.json', { cache: 'no-store' })
  .then((response) => {
    if (!response.ok) throw new Error('release metadata unavailable');
    return response.json();
  })
  .then((release) => {
    // latest.json is written by the Mac release script: downloadUrl points at an immutable versioned APK on this site.
    const apkPath = /^\/releases\/urbelyx-staff-\d+\.\d+\.\d+\.apk$/;
    let href = '';
    try {
      const url = new URL(release.downloadUrl, window.location.origin);
      if (url.origin === window.location.origin && apkPath.test(url.pathname)) href = url.pathname;
    } catch {}
    if (release.available !== true || typeof release.version !== 'string' || !href) return;

    downloadLink.href = href;
    // Имя файла на сайте проверяет обновлятель; человеку сохраняем под названием приложения.
    downloadLink.download = `yadro-${release.version}.apk`;
    downloadLink.setAttribute('aria-disabled', 'false');
    downloadLink.removeAttribute('tabindex');
    statusTitle.textContent = `Доступна версия ${release.version}`;

    // Size only: the build number and the checksum are for checking the file, not for reading.
    statusMessage.textContent = Number.isSafeInteger(release.sizeBytes)
      ? `Размер ${(release.sizeBytes / 1024 / 1024).toFixed(1)} МБ`
      : 'Нажмите кнопку ниже, чтобы скачать.';

    // «Что нового» as a list, every line (the manifest allows up to 30), never glued into one paragraph.
    const changes = Array.isArray(release.changelog)
      ? release.changelog.filter((line) => typeof line === 'string' && line.trim()).slice(0, 30)
      : [];
    if (changes.length) {
      const list = document.getElementById('changes-list');
      for (const line of changes) {
        const item = document.createElement('li');
        item.textContent = line.trim();
        list.append(item);
      }
      document.getElementById('changes').hidden = false;
    }

    if (typeof release.sha256 === 'string' && /^[a-f0-9]{64}$/i.test(release.sha256)) {
      checksum.textContent = `SHA-256: ${release.sha256}`;
      document.getElementById('checksum-box').hidden = false;
    }
  })
  .catch(() => {});
