import { link, lstat, mkdir, mkdtemp, open, readFile, readdir, realpath, rename, rm, stat, truncate } from 'node:fs/promises';
const origMaterializePosix = JsonlSessionPersistence.prototype.materializePosix;
JsonlSessionPersistence.prototype.materializePosix = async function (project, dir, finalPath, id, content) {
  await mkdir(this.root, { recursive: true, mode: 448 });
  await this.syncDirPosix(dirname(this.root));
  await mkdir(project, { recursive: true, mode: 448 });
  await this.syncDirPosix(this.root);
  await mkdir(dir, { recursive: true, mode: 448 });
  await this.syncDirPosix(project);
  await this.rejectExistingLog(finalPath, id);
  const tmp = await this.writeSyncedTempFile(finalPath, content);
  let linked = false;
  try {
    try {
      await link(tmp, finalPath);
      linked = true;
    } catch (error) {
      if (error?.code === 'EACCES' || error?.code === 'EPERM' || error?.code === 'EXDEV') await rename(tmp, finalPath);
      else throw error;
      linked = true;
    }
  } finally {
    if (!linked) await rm(tmp, { force: true });
  }
  await this.syncDirPosix(dir);
  try {
    await rm(tmp, { force: true });
  } catch (_redundantTempRemoveFailed) {}
};
