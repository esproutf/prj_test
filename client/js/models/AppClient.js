/**
 * Сетевой клиент (слой Model в клиентском MVC).
 * Отправляет JSON-команды по TCP/HTTP на указанный IP-адрес и порт сервера,
 * а также реализует порционную (чанк-ориентированную) передачу файлов.
 */
export class ApiClient {
  constructor(state) {
    this.state = state;
    this.chunkSizeBytes = 48 * 1024; // 48 КБ на блок для наглядного анализа в Wireshark
    this.onUnauthorized = null;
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
    } catch (_) {
      throw new Error(`Нет связи с сервером ${this.state.serverIp}:${this.state.serverPort}. Проверьте IP, порт и запуск Java-сервера.`);
    }

    const rawText = await response.text();
    let json;
    try {
      json = rawText ? JSON.parse(rawText) : null;
    } catch (_) {
      throw new Error(`Сервер вернул некорректный ответ (HTTP ${response.status})`);
    }

    if (!json || json.status !== 'OK') {
      const err = new Error(json?.message || `Ошибка выполнения команды (HTTP ${response.status})`);
      err.code = json?.code || response.status;
      if (err.code === 409) {
        this.state.setConflict(err.message);
      } else if (err.code === 401 && command !== 'LOGIN' && typeof this.onUnauthorized === 'function') {
        this.onUnauthorized(err.message);
      }
      throw err;
    }
    return json.data;
  }

  async uploadFileInChunks(file, metadata, onProgress) {
    if (!file || file.size === 0) {
      throw new Error('Выберите непустой файл размером от 1 байта');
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

  async downloadFileInChunks(documentId, versionNumber = null, onProgress) {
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