/**
 * Сетевой клиент (слой Model в клиентском MVC).
 */
export class ApiClient {
  constructor(state) {
    this.state = state;
    this.chunkSizeBytes = 48 * 1024;
    this.maxUploadBytes = 25 * 1024 * 1024;
    this.onUnauthorized = null;
    this.onConnectivityChange = null;
  }

  getEndpointUrl() {
    const ip = (this.state.serverIp || '127.0.0.1').trim();
    const port = String(this.state.serverPort || '5555').trim();
    return `http://${ip}:${port}/api`;
  }

  async sendCommand(command, params = {}) {
    const payload = {
      command,
      token: this.state.token || null,
      params
    };

    let response;
    try {
      response = await fetch(this.getEndpointUrl(), {
        method: 'POST',
        headers: { 'Content-Type': 'application/json; charset=UTF-8' },
        body: JSON.stringify(payload)
      });
      this.notifyConnectivity(true);
    } catch (_) {
      this.notifyConnectivity(false);
      throw new Error('Не удалось связаться с сервером. Проверьте сетевое подключение и повторите попытку.');
    }

    const rawText = await response.text();
    let json;
    try {
      json = rawText ? JSON.parse(rawText) : null;
    } catch (_) {
      throw new Error(`Сервер вернул некорректный ответ (HTTP ${response.status})`);
    }

    if (!json || json.status !== 'OK') {
      const msg = json?.message || `Ошибка выполнения команды (HTTP ${response.status})`;
      const err = new Error(msg);
      err.code = json?.code || response.status;
      if (err.code === 409 && msg.startsWith('Конфликт версий:')) {
        this.state.setConflict(msg);
      } else if (err.code === 401 && command !== 'LOGIN' && typeof this.onUnauthorized === 'function') {
        this.onUnauthorized(msg);
      }
      throw err;
    }
    return json.data;
  }

  notifyConnectivity(online) {
    if (this.state.serverOnline !== online) {
      this.state.serverOnline = online;
      if (typeof this.onConnectivityChange === 'function') {
        this.onConnectivityChange(online);
      }
    }
  }

  async uploadFileInChunks(file, metadata, onProgress) {
    if (!file || file.size === 0) {
      throw new Error('Выберите непустой файл размером от 1 байта');
    }
    if (file.size > this.maxUploadBytes) {
      throw new Error(`Размер файла превышает допустимый лимит (${Math.round(this.maxUploadBytes / (1024 * 1024))} МБ)`);
    }
    const arrayBuffer = await file.arrayBuffer();
    const bytes = new Uint8Array(arrayBuffer);
    const totalSize = bytes.length;
    const totalChunks = Math.max(1, Math.ceil(totalSize / this.chunkSizeBytes));

    const initResult = await this.sendCommand('DOCUMENT_UPLOAD_INIT', {
      fileName: file.name,
      mimeType: file.type || 'application/octet-stream',
      totalSize,
      totalChunks,
      docType: metadata.docType,
      title: metadata.title,
      tenantId: metadata.tenantId,
      contractId: metadata.contractId || null,
      existingDocumentId: metadata.existingDocumentId || null,
      comment: metadata.comment || 'Загрузка файла'
    });

    const uploadId = initResult.uploadId;
    for (let i = 0; i < totalChunks; i++) {
      const start = i * this.chunkSizeBytes;
      const end = Math.min(start + this.chunkSizeBytes, totalSize);
      const slice = bytes.slice(start, end);
      const base64 = this.uint8ToBase64(slice);

      await this.sendCommand('DOCUMENT_UPLOAD_CHUNK', {
        uploadId,
        chunkIndex: i,
        chunkSize: slice.length,
        dataBase64: base64
      });

      if (typeof onProgress === 'function') {
        onProgress(Math.round(((i + 1) / totalChunks) * 100));
      }
    }

    return await this.sendCommand('DOCUMENT_UPLOAD_FINISH', { uploadId });
  }

  async fetchDocumentBlob(documentId, versionNumber = null, onProgress) {
    let offset = 0;
    const parts = [];
    let fileName = 'document.bin';
    let mimeType = 'application/octet-stream';
    let hasMore = true;

    while (hasMore) {
      const chunkResp = await this.sendCommand('DOCUMENT_DOWNLOAD_CHUNK', {
        documentId,
        versionNumber,
        offset,
        chunkSize: this.chunkSizeBytes
      });

      fileName = chunkResp.fileName || fileName;
      mimeType = chunkResp.mimeType || mimeType;
      if (chunkResp.chunkBase64) {
        parts.push(this.base64ToUint8(chunkResp.chunkBase64));
      }
      offset += Number(chunkResp.chunkSize || 0);
      hasMore = Boolean(chunkResp.hasMore) && Number(chunkResp.chunkSize || 0) > 0;

      if (typeof onProgress === 'function' && chunkResp.totalSize > 0) {
        onProgress(Math.min(100, Math.round((offset / chunkResp.totalSize) * 100)));
      }
    }

    const blob = new Blob(parts, { type: mimeType });
    return { blob, fileName, mimeType };
  }

  async downloadFileInChunks(documentId, versionNumber = null, onProgress) {
    const { blob, fileName } = await this.fetchDocumentBlob(documentId, versionNumber, onProgress);
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = fileName;
    document.body.appendChild(link);
    link.click();
    link.remove();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  }

  uint8ToBase64(bytes) {
    let binary = '';
    const step = 0x8000;
    for (let i = 0; i < bytes.length; i += step) {
      const sub = bytes.subarray(i, i + step);
      binary += String.fromCharCode.apply(null, sub);
    }
    return btoa(binary);
  }

  base64ToUint8(base64) {
    const binary = atob(base64);
    const bytes = new Uint8Array(binary.length);
    for (let i = 0; i < binary.length; i++) {
      bytes[i] = binary.charCodeAt(i);
    }
    return bytes;
  }
}