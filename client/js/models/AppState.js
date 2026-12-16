/**
 * Состояние клиентского приложения (слой Model в клиентском MVC).
 */
export class AppState {
  constructor() {
    this.serverIp = localStorage.getItem('malldocs_ip') || '127.0.0.1';
    this.serverPort = localStorage.getItem('malldocs_port') || '5555';
    this.token = sessionStorage.getItem('malldocs_token') || null;
    this.user = this.readStoredUser();

    this.activeView = 'dashboard';
    this.conflictMessage = null;

    this.summary = null;
    this.tenants = [];
    this.premises = [];
    this.contracts = [];
    this.documents = [];
    this.charges = [];
    this.tickets = [];
    this.users = [];
    this.directories = [];
    this.auditLogs = [];
    this.notifications = [];

    this.premiseDisplayMode = 'table'; // 'table' | 'floor'
    this.selectedFloor = 1;
    this.filters = {
      tenantSearch: '',
      tenantStatus: 'ALL',
      premiseFloor: 'ALL',
      premiseStatus: 'ALL',
      contractStatus: 'ALL',
      docType: 'ALL',
      docSearch: '',
      docContract: '',
      onlyDebtors: false,
      ticketStatus: 'ALL',
      auditUser: '',
      auditAction: ''
    };
  }

  readStoredUser() {
    try {
      return JSON.parse(sessionStorage.getItem('malldocs_user') || 'null');
    } catch (_) {
      sessionStorage.removeItem('malldocs_user');
      sessionStorage.removeItem('malldocs_token');
      return null;
    }
  }

  setConnection(ip, port) {
    this.serverIp = ip;
    this.serverPort = port;
    localStorage.setItem('malldocs_ip', ip);
    localStorage.setItem('malldocs_port', String(port));
  }

  setSession(token, user) {
    this.token = token;
    this.user = user;
    sessionStorage.setItem('malldocs_token', token);
    sessionStorage.setItem('malldocs_user', JSON.stringify(user));
  }

  clearSession() {
    this.token = null;
    this.user = null;
    this.conflictMessage = null;
    sessionStorage.removeItem('malldocs_token');
    sessionStorage.removeItem('malldocs_user');
  }

  setConflict(message) {
    this.conflictMessage = message;
  }

  clearConflict() {
    this.conflictMessage = null;
  }
}