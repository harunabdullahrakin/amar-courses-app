const repo = 'harunabdullahrakin/amar-courses-app';
const releaseUrl = 'https://github.com/' + repo + '/releases';
const platforms = {
  android: [['Android APK', /\.apk$/i]],
  ios: [['iOS IPA', /\.ipa$/i]],
  windows: [['Windows installer', /\.exe$|\.msi$/i]],
  linux: [['AppImage', /\.appimage$/i], ['Debian package', /\.deb$/i]],
};

function validAsset(asset) {
  try {
    const url = new URL(asset.browser_download_url);
    return asset.state === 'uploaded' && url.origin === 'https://github.com' &&
      url.pathname.startsWith('/' + repo + '/releases/download/');
  } catch { return false; }
}

function render(releases) {
  const published = releases.filter((release) => !release.draft && release.published_at && Array.isArray(release.assets))
    .sort((a, b) => Date.parse(b.published_at) - Date.parse(a.published_at));
  for (const [platform, types] of Object.entries(platforms)) {
    const container = document.querySelector('[data-platform="' + platform + '"] .platform-links');
    container.replaceChildren();
    for (const [label, pattern] of types) {
      for (const release of published) {
        const asset = release.assets.find((item) => pattern.test(item.name) && validAsset(item));
        if (!asset) continue;
        const link = document.createElement('a');
        link.className = 'asset';
        link.href = asset.browser_download_url;
        link.textContent = label + ' ↓';
        const meta = document.createElement('small');
        meta.className = 'build-meta';
        meta.textContent = release.tag_name + (release.prerelease ? ' · Preview' : '') +
          (asset.size > 0 ? ' · ' + (asset.size / 1048576).toFixed(0) + ' MB' : '');
        container.append(link, meta);
        break;
      }
    }
    if (!container.childElementCount) {
      const link = document.createElement('a');
      link.className = 'text-link';
      link.href = releaseUrl;
      link.textContent = 'Check GitHub Releases ↗';
      container.append(link);
    }
  }
}

async function fetchReleases(url) {
  try {
    const response = await fetch(url, { signal: AbortSignal.timeout(5000) });
    if (response.ok) {
      const result = await response.json();
      if (Array.isArray(result)) return result;
    }
  } catch {}
  return null;
}

const status = document.getElementById('release-status');
const live = await fetchReleases('https://api.github.com/repos/' + repo + '/releases?per_page=20');
const data = live ?? await fetchReleases('./release-index.json') ?? [];
render(data);
status.textContent = live ? '' : data.length
  ? 'Showing the most recent saved release list.'
  : 'The live release list is unavailable. Open GitHub Releases for current builds.';
