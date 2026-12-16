export class MallModel {
  constructor(state, api) {
    this.state = state;
    this.api = api;
  }

  setUnauthorizedHandler(handler) {
    this.api.onUnauthorized = handler;
  }

  getState() {
    return this.state;
  }

  getMaxUploadBytes() {
    return this.api.maxUploadBytes;
  }

  setConnection(ip, port) {
    this.state.setConnection(ip, port);
  }

  async pingServer(ip, port) {
    this.state.setConnection(ip, port);
    const data = await this.api.sendCommand('PING');
    if (data?.maxUploadBytes) {
      this.api.maxUploadBytes = Number(data.maxUploadBytes);
    }
    return data;
  }

  async login(ip, port, login, password) {
    this.state.setConnection(ip, port);
    const res = await this.api.sendCommand('LOGIN', { login, password });
    if (res?.maxUploadBytes) {
      this.api.maxUploadBytes = Number(res.maxUploadBytes);
    }
    this.state.setSession(res.token, res.user);
    return res.user;
  }

  async logout() {
    try {
      await this.api.sendCommand('LOGOUT');
    } catch (_) {
      // Игнорируем сетевую ошибку при выходе
    }
    this.state.clearSession();
  }

  clearSession() {
    this.state.clearSession();
  }

  async checkSession() {
    if (!this.state.token) return null;
    return await this.api.sendCommand('WHOAMI');
  }

  async changePassword(oldPassword, newPassword) {
    return await this.api.sendCommand('CHANGE_PASSWORD', { oldPassword, newPassword });
  }

  async loadDirectories() {
    try {
      this.state.directories = await this.api.sendCommand('DIRECTORY_LIST', {});
    } catch (_) {
      this.state.directories = [];
    }
    return this.state.directories;
  }

  async loadNotifications() {
    const list = await this.api.sendCommand('NOTIFICATION_LIST', {});
    this.state.notifications = list || [];
    return this.state.notifications;
  }

  async markNotificationRead(id) {
    await this.api.sendCommand('NOTIFICATION_MARK_READ', { id });
    return await this.loadNotifications();
  }

  async markAllNotificationsRead() {
    const res = await this.api.sendCommand('NOTIFICATION_MARK_ALL_READ');
    await this.loadNotifications();
    return res;
  }

  async refreshActiveViewData() {
    const v = this.state.activeView;
    const isTenant = this.state.user?.role === 'TENANT';

    if (v === 'dashboard') {
      this.state.summary = await this.api.sendCommand('DASHBOARD_SUMMARY');
    } else if (v === 'tenants') {
      this.state.tenants = await this.api.sendCommand('TENANT_LIST', {
        search: this.state.filters.tenantSearch,
        category: this.state.filters.tenantCategory,
        status: this.state.filters.tenantStatus
      });
    } else if (v === 'premises') {
      const [premises, contracts] = await Promise.all([
        this.api.sendCommand('PREMISE_LIST', { status: this.state.filters.premiseStatus }),
        isTenant ? Promise.resolve([]) : this.api.sendCommand('CONTRACT_LIST', { status: 'ACTIVE' })
      ]);
      this.state.premises = premises || [];
      if (!isTenant) this.state.contracts = contracts || [];
    } else if (v === 'contracts') {
      this.state.contracts = await this.api.sendCommand('CONTRACT_LIST', {
        status: this.state.filters.contractStatus
      });
    } else if (v === 'documents') {
      const [docs, tenants] = await Promise.all([
        this.api.sendCommand('DOCUMENT_LIST', {
          tenantId: isTenant ? null : (this.state.filters.docTenantId ? Number(this.state.filters.docTenantId) : null),
          docType: this.state.filters.docType,
          dateFrom: this.state.filters.docDateFrom || null,
          dateTo: this.state.filters.docDateTo || null,
          search: this.state.filters.docSearch,
          contractNumber: this.state.filters.docContract
        }),
        isTenant ? Promise.resolve([]) : this.api.sendCommand('TENANT_LIST', {})
      ]);
      this.state.documents = docs || [];
      if (!isTenant) this.state.tenants = tenants || [];
    } else if (v === 'billing') {
      const [charges, tenants] = await Promise.all([
        this.api.sendCommand('CHARGE_LIST', {
          status: this.state.filters.chargeStatus,
          tenantId: isTenant ? null : (this.state.filters.chargeTenantId ? Number(this.state.filters.chargeTenantId) : null),
          onlyDebtors: this.state.filters.onlyDebtors
        }),
        isTenant ? Promise.resolve([]) : this.api.sendCommand('TENANT_LIST', {})
      ]);
      this.state.charges = charges || [];
      if (!isTenant) this.state.tenants = tenants || [];
    } else if (v === 'tickets') {
      this.state.tickets = await this.api.sendCommand('TICKET_LIST', {
        status: this.state.filters.ticketStatus,
        priority: this.state.filters.ticketPriority
      });
    } else if (v === 'reports') {
      const [premises, contracts, charges] = await Promise.all([
        this.api.sendCommand('PREMISE_LIST', {}),
        this.api.sendCommand('CONTRACT_LIST', {}),
        this.api.sendCommand('CHARGE_LIST', {})
      ]);
      this.state.premises = premises || [];
      this.state.contracts = contracts || [];
      this.state.charges = charges || [];
    } else if (v === 'users') {
      const [users, tenants] = await Promise.all([
        this.api.sendCommand('USER_LIST'),
        this.api.sendCommand('TENANT_LIST', {})
      ]);
      this.state.users = users || [];
      this.state.tenants = tenants || [];
    } else if (v === 'directories') {
      await this.loadDirectories();
    } else if (v === 'audit') {
      this.state.auditLogs = await this.api.sendCommand('AUDIT_LIST', {
        userLogin: this.state.filters.auditUser,
        action: this.state.filters.auditAction,
        dateFrom: this.state.filters.auditDateFrom || null,
        dateTo: this.state.filters.auditDateTo || null
      });
    } else if (v === 'backup') {
      this.state.backups = await this.api.sendCommand('BACKUP_LIST');
    }
  }

  // --- Арендаторы ---
  async listTenants(params = {}) {
    return await this.api.sendCommand('TENANT_LIST', params);
  }

  async createTenant(payload) {
    return await this.api.sendCommand('TENANT_CREATE', payload);
  }

  async updateTenant(payload) {
    return await this.api.sendCommand('TENANT_UPDATE', payload);
  }

  async deleteTenant(id) {
    return await this.api.sendCommand('TENANT_DELETE', { id });
  }

  async loadTenantProfileData(tenantId) {
    const [contracts, documents, charges, tickets] = await Promise.all([
      this.api.sendCommand('CONTRACT_LIST', { tenantId }),
      this.api.sendCommand('DOCUMENT_LIST', { tenantId }),
      this.api.sendCommand('CHARGE_LIST', { tenantId }),
      this.api.sendCommand('TICKET_LIST', { tenantId })
    ]);
    return {
      contracts: contracts || [],
      documents: documents || [],
      charges: charges || [],
      tickets: tickets || []
    };
  }

  // --- Помещения ---
  async listPremises(params = {}) {
    return await this.api.sendCommand('PREMISE_LIST', params);
  }

  async createPremise(payload) {
    return await this.api.sendCommand('PREMISE_CREATE', payload);
  }

  async updatePremise(payload) {
    return await this.api.sendCommand('PREMISE_UPDATE', payload);
  }

  // --- Договоры ---
  async listContracts(params = {}) {
    return await this.api.sendCommand('CONTRACT_LIST', params);
  }

  async createContract(payload) {
    return await this.api.sendCommand('CONTRACT_CREATE', payload);
  }

  async updateContract(payload) {
    return await this.api.sendCommand('CONTRACT_UPDATE', payload);
  }

  async renewContract(payload) {
    return await this.api.sendCommand('CONTRACT_RENEW', payload);
  }

  async terminateContract(id, version) {
    return await this.api.sendCommand('CONTRACT_TERMINATE', { id, version });
  }

  async deleteContract(id) {
    return await this.api.sendCommand('CONTRACT_DELETE', { id });
  }

  // --- Документы ---
  async uploadDocument(file, metadata, onProgress) {
    return await this.api.uploadFileInChunks(file, metadata, onProgress);
  }

  async updateDocumentMeta(payload) {
    return await this.api.sendCommand('DOCUMENT_UPDATE', payload);
  }

  async downloadDocument(docId, versionNumber = null) {
    return await this.api.downloadFileInChunks(docId, versionNumber);
  }

  async fetchDocumentBlob(docId, versionNumber = null) {
    return await this.api.fetchDocumentBlob(docId, versionNumber);
  }

  async listDocumentVersions(documentId) {
    return await this.api.sendCommand('DOCUMENT_VERSIONS', { documentId });
  }

  // --- Биллинг ---
  async createCharge(payload) {
    return await this.api.sendCommand('CHARGE_CREATE', payload);
  }

  async createBatchCharges(payload) {
    return await this.api.sendCommand('CHARGE_BATCH_CREATE', payload);
  }

  async recordPayment(payload) {
    return await this.api.sendCommand('PAYMENT_RECORD', payload);
  }

  // --- Обращения ---
  async refreshTickets() {
    this.state.tickets = await this.api.sendCommand('TICKET_LIST', {
      status: this.state.filters.ticketStatus,
      priority: this.state.filters.ticketPriority
    }) || [];
    return this.state.tickets;
  }

  async createTicket(payload) {
    return await this.api.sendCommand('TICKET_CREATE', payload);
  }

  async updateTicket(payload) {
    return await this.api.sendCommand('TICKET_UPDATE', payload);
  }

  async deleteTicket(id) {
    return await this.api.sendCommand('TICKET_DELETE', { id });
  }

  async addTicketComment(ticketId, message) {
    return await this.api.sendCommand('TICKET_COMMENT_ADD', { ticketId, message });
  }

  async deleteTicketComment(commentId) {
    return await this.api.sendCommand('TICKET_COMMENT_DELETE', { commentId });
  }

  // --- Отчёты ---
  async exportReportCsv(reportType) {
    return await this.api.sendCommand('REPORT_CSV', { reportType });
  }

  // --- Администрирование ---
  async createUser(payload) {
    return await this.api.sendCommand('USER_CREATE', payload);
  }

  async updateUser(payload) {
    return await this.api.sendCommand('USER_UPDATE', payload);
  }

  async deleteUser(id) {
    return await this.api.sendCommand('USER_DELETE', { id });
  }

  async createDirectory(payload) {
    return await this.api.sendCommand('DIRECTORY_CREATE', payload);
  }

  async updateDirectory(payload) {
    return await this.api.sendCommand('DIRECTORY_UPDATE', payload);
  }

  async deleteDirectory(id) {
    return await this.api.sendCommand('DIRECTORY_DELETE', { id });
  }

  async exportAuditCsv() {
    return await this.api.sendCommand('AUDIT_EXPORT_CSV', {
      userLogin: this.state.filters.auditUser,
      action: this.state.filters.auditAction,
      dateFrom: this.state.filters.auditDateFrom || null,
      dateTo: this.state.filters.auditDateTo || null
    });
  }

  async createBackup() {
    return await this.api.sendCommand('BACKUP_CREATE');
  }

  async downloadServerBackup(fileName) {
    return await this.api.sendCommand('BACKUP_DOWNLOAD', { fileName });
  }

  async restoreBackupFromJson(backupJson) {
    return await this.api.sendCommand('BACKUP_RESTORE', { backupJson });
  }

  async restoreBackupFromFile(fileName) {
    return await this.api.sendCommand('BACKUP_RESTORE', { fileName });
  }
}
