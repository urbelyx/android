import { readFile } from 'node:fs/promises';

export function assertVersionCodeAdvance(previousVersionCode, nextVersionCode, { previousVersion, nextVersion, previousSha256, nextSha256 } = {}) {
  const previous = Number(previousVersionCode);
  const next = Number(nextVersionCode);
  const exactResume = typeof previousVersion === 'string' && typeof nextVersion === 'string'
    && typeof previousSha256 === 'string' && /^[a-f0-9]{64}$/u.test(previousSha256)
    && previousVersion === nextVersion && previousSha256 === nextSha256 && previous === next;
  const sameVersionReplacement = typeof previousVersion === 'string' && previousVersion === nextVersion && !exactResume;
  if (!Number.isSafeInteger(next) || next <= 0 || sameVersionReplacement
      || (Number.isSafeInteger(previous) && previous > 0 && next <= previous && !exactResume)) {
    throw new TypeError('versionCode must advance; only the exact same version and SHA-256 may resume Core activation');
  }
  return true;
}

if (process.argv[1] && new URL(import.meta.url).pathname === process.argv[1]) {
  try {
    const manifest = JSON.parse(await readFile(process.argv[2], 'utf8'));
    assertVersionCodeAdvance(manifest.versionCode || 0, process.argv[3]);
  } catch (error) {
    console.error(error.message);
    process.exitCode = 1;
  }
}
