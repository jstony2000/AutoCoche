/**
 * AutoCoche - Backend personal en Google Drive (Google Apps Script)
 *
 * Guarda una copia por perfil ("AutoCoche-tony.json", "AutoCoche-vane.json", etc.)
 * dentro de la carpeta "AutoCoche Backups" de tu Google Drive, manteniendo el
 * historial de revisiones automático de Google Drive al sobrescribir cada archivo.
 */

const SECRET_KEY = 'CAMBIA_ESTA_CLAVE_POR_UNA_TUYA';
const FOLDER_NAME = 'AutoCoche Backups';
const FILE_PREFIX = 'AutoCoche-';
const MAX_PAYLOAD_BYTES = 512 * 1024;

function doGet(e) {
  return jsonResponse_({
    ok: true,
    service: 'AutoCoche Cloud Backup',
    version: 1,
    hint: 'Usa POST desde la app AutoCoche.'
  });
}

function doPost(e) {
  try {
    if (!SECRET_KEY || SECRET_KEY === 'CAMBIA_ESTA_CLAVE_POR_UNA_TUYA') {
      return jsonResponse_({
        ok: false,
        error: 'secret_not_configured',
        message: 'Debes cambiar SECRET_KEY en AutoCocheBackup.gs antes de usarlo.'
      });
    }

    const rawBody = e && e.postData && e.postData.contents ? String(e.postData.contents) : '';
    if (!rawBody) {
      return jsonResponse_({
        ok: false,
        error: 'empty_body',
        message: 'Petición vacía.'
      });
    }

    let payload;
    try {
      payload = JSON.parse(rawBody);
    } catch (parseErr) {
      return jsonResponse_({
        ok: false,
        error: 'invalid_json',
        message: 'JSON de petición no válido.'
      });
    }

    if (!payload || typeof payload !== 'object' || Array.isArray(payload)) {
      return jsonResponse_({
        ok: false,
        error: 'invalid_payload',
        message: 'Formato de petición no válido.'
      });
    }

    if (!constantTimeEquals_(String(payload.secret || ''), SECRET_KEY)) {
      return jsonResponse_({
        ok: false,
        error: 'unauthorized',
        message: 'Clave secreta incorrecta.'
      });
    }

    const action = String(payload.action || '').trim().toLowerCase();
    if (action === 'ping') {
      return handlePing_();
    }
    if (action === 'upload') {
      return handleUpload_(payload);
    }
    if (action === 'list') {
      return handleList_();
    }
    if (action === 'download') {
      return handleDownload_(payload);
    }

    return jsonResponse_({
      ok: false,
      error: 'unknown_action',
      message: 'Acción no soportada: ' + action
    });
  } catch (err) {
    return jsonResponse_({
      ok: false,
      error: 'internal_error',
      message: err && err.message ? String(err.message) : String(err)
    });
  }
}

function handlePing_() {
  const folder = getOrCreateFolder_();
  let count = 0;
  const files = folder.getFiles();
  while (files.hasNext()) {
    const f = files.next();
    if (isProfileBackupFileName_(f.getName())) {
      count++;
    }
  }
  return jsonResponse_({
    ok: true,
    folder: FOLDER_NAME,
    profiles_count: count
  });
}

function handleUpload_(payload) {
  const backup = payload.backup;
  if (!backup || typeof backup !== 'object' || Array.isArray(backup)) {
    return jsonResponse_({
      ok: false,
      error: 'invalid_backup',
      message: 'Falta el objeto backup o no es válido.'
    });
  }

  const profileName = sanitizeDisplayName_(payload.profile_name || payload.profile_id || 'Principal');
  const profileId = sanitizeProfileId_(payload.profile_id || profileName);
  const nowMs = Date.now();
  const updatedAt = new Date(nowMs).toISOString();

  const rawSummary = payload.summary && typeof payload.summary === 'object' ? payload.summary : {};
  const summary = {
    vehicles_configured: toSafeInt_(rawSummary.vehicles_configured),
    playlists_count: toSafeInt_(rawSummary.playlists_count),
    apps_count: toSafeInt_(rawSummary.apps_count)
  };

  const envelope = {
    cloud_schema: 1,
    profile_id: profileId,
    profile_name: profileName,
    updated_at: updatedAt,
    updated_at_ms: nowMs,
    device_name: String(payload.device_name || '').trim().slice(0, 64),
    app_version: String(payload.app_version || '').trim().slice(0, 48),
    summary: summary,
    backup: backup
  };

  const serialized = JSON.stringify(envelope, null, 2);
  const byteSize = Utilities.newBlob(serialized, 'application/json').getBytes().length;
  if (byteSize > MAX_PAYLOAD_BYTES) {
    return jsonResponse_({
      ok: false,
      error: 'payload_too_large',
      message: 'La copia supera el tamaño máximo permitido (512 KB).'
    });
  }

  const lock = LockService.getScriptLock();
  if (!lock.tryLock(10000)) {
    return jsonResponse_({
      ok: false,
      error: 'busy',
      message: 'Otro dispositivo está guardando en este momento. Inténtalo en unos segundos.'
    });
  }

  try {
    const folder = getOrCreateFolder_();
    const fileName = FILE_PREFIX + profileId + '.json';
    const existing = findFileByName_(folder, fileName);
    if (existing) {
      existing.setContent(serialized);
    } else {
      folder.createFile(fileName, serialized, MimeType.PLAIN_TEXT);
    }

    return jsonResponse_({
      ok: true,
      profile: buildProfileMetadata_(envelope, fileName)
    });
  } finally {
    lock.releaseLock();
  }
}

function handleList_() {
  const folder = getOrCreateFolder_();
  const files = folder.getFiles();
  const profiles = [];

  while (files.hasNext()) {
    const file = files.next();
    const name = file.getName();
    if (!isProfileBackupFileName_(name)) continue;

    try {
      const text = file.getBlob().getDataAsString('UTF-8');
      const parsed = JSON.parse(text);
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
        profiles.push(buildProfileMetadata_(parsed, name, file));
      }
    } catch (ignoreErr) {
      // Ignora archivos corruptos o ajenos dentro de la carpeta
    }
  }

  profiles.sort(function (a, b) {
    return (b.updated_at_ms || 0) - (a.updated_at_ms || 0);
  });

  return jsonResponse_({
    ok: true,
    profiles: profiles
  });
}

function handleDownload_(payload) {
  const profileId = sanitizeProfileId_(payload.profile_id || payload.profile_name || '');
  const folder = getOrCreateFolder_();
  const fileName = FILE_PREFIX + profileId + '.json';
  const file = findFileByName_(folder, fileName);

  if (!file) {
    return jsonResponse_({
      ok: false,
      error: 'not_found',
      message: 'No existe una copia en Drive para el perfil "' + profileId + '".'
    });
  }

  let parsed;
  try {
    parsed = JSON.parse(file.getBlob().getDataAsString('UTF-8'));
  } catch (parseErr) {
    return jsonResponse_({
      ok: false,
      error: 'invalid_stored_backup',
      message: 'El archivo guardado en Drive está dañado o no es JSON válido.'
    });
  }

  return jsonResponse_({
    ok: true,
    profile: buildProfileMetadata_(parsed, fileName, file),
    envelope: parsed
  });
}

function buildProfileMetadata_(envelope, fileName, fileOpt) {
  const fallbackId = fileName
    ? sanitizeProfileId_(fileName.slice(FILE_PREFIX.length, -'.json'.length))
    : 'principal';
  const profileId = sanitizeProfileId_(envelope.profile_id || fallbackId);
  const profileName = sanitizeDisplayName_(envelope.profile_name || profileId);
  const lastUpdatedMs = envelope.updated_at_ms
    ? Number(envelope.updated_at_ms)
    : (fileOpt ? fileOpt.getLastUpdated().getTime() : 0);
  const updatedAt = envelope.updated_at
    ? String(envelope.updated_at)
    : (lastUpdatedMs > 0 ? new Date(lastUpdatedMs).toISOString() : '');
  const summaryRaw = envelope.summary && typeof envelope.summary === 'object' ? envelope.summary : {};

  return {
    profile_id: profileId,
    profile_name: profileName,
    updated_at: updatedAt,
    updated_at_ms: isNaN(lastUpdatedMs) ? 0 : lastUpdatedMs,
    device_name: String(envelope.device_name || ''),
    app_version: String(envelope.app_version || ''),
    summary: {
      vehicles_configured: toSafeInt_(summaryRaw.vehicles_configured),
      playlists_count: toSafeInt_(summaryRaw.playlists_count),
      apps_count: toSafeInt_(summaryRaw.apps_count)
    }
  };
}

function getOrCreateFolder_() {
  const folders = DriveApp.getFoldersByName(FOLDER_NAME);
  if (folders.hasNext()) {
    return folders.next();
  }
  return DriveApp.createFolder(FOLDER_NAME);
}

function findFileByName_(folder, fileName) {
  const files = folder.getFilesByName(fileName);
  return files.hasNext() ? files.next() : null;
}

function isProfileBackupFileName_(name) {
  return Boolean(
    name &&
    name.indexOf(FILE_PREFIX) === 0 &&
    name.lastIndexOf('.json') === name.length - '.json'.length &&
    name.length > FILE_PREFIX.length + '.json'.length
  );
}

function sanitizeDisplayName_(raw) {
  const cleaned = String(raw || '')
    .replace(/[\u0000-\u001F\u007F]/g, ' ')
    .trim()
    .slice(0, 24);
  return cleaned || 'Principal';
}

function sanitizeProfileId_(raw) {
  let text = String(raw || '').trim();
  if (typeof text.normalize === 'function') {
    text = text.normalize('NFD').replace(/[\u0300-\u036f]/g, '');
  }
  text = text
    .toLowerCase()
    .replace(/[^a-z0-9_-]+/g, '-')
    .replace(/-+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 24)
    .replace(/-+$/g, '');
  return text || 'principal';
}

function toSafeInt_(val) {
  const n = Number(val);
  return isFinite(n) && n >= 0 ? Math.floor(n) : 0;
}

function constantTimeEquals_(a, b) {
  const strA = String(a || '');
  const strB = String(b || '');
  const maxLen = Math.max(strA.length, strB.length);
  let diff = strA.length ^ strB.length;
  for (let i = 0; i < maxLen; i++) {
    const codeA = i < strA.length ? strA.charCodeAt(i) : 0;
    const codeB = i < strB.length ? strB.charCodeAt(i) : 0;
    diff |= codeA ^ codeB;
  }
  return diff === 0;
}

function jsonResponse_(obj) {
  return ContentService
    .createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}
