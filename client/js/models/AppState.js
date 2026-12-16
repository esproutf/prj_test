export class AppState {
  constructor() {
    this.serverIp = localStorage.getItem('malldocs_ip') || window.location.hostname || '127.0.0.1';
    this.serverPort = localStorage.getItem('malldocs_port') || '5555';
    this.token = sessionStorage.getItem('malldocs_token') || null;
    this.user = this.readStoredUser();
    this.maxUploadBytes = 25 * 1024 * 1024;
    this.serverOnline = true;

    this.activeView = 'dashboard';
    this.conflictMessage = null;
    this.lastRenderSignature = '';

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
    this.serverBackups = [];

    this.premiseDisplayMode = 'table'; // 'table' | 'floor'
    this.selectedFloor = 1;
    this.reportTab = 'OCCUPANCY'; // 'OCCUPANCY' | 'CONTRACTS' | 'DEBT'
    this.notifOnlyUnread = false;
    this.filters = this.defaultFilters();
  }

  defaultFilters() {
    return {
      tenantSearch: '',
      tenantCategory: 'ALL',
      tenantStatus: 'ALL',
      premiseStatus: 'ALL',
      premiseFloor: 'ALL',
      contractStatus: 'ALL',
      contractSearch: '',
      docType: 'ALL',
      docTenantId: '',
      docDateFrom: '',
      docDateTo: '',
      docSearch: '',
      docContract: '',
      chargeStatus: 'ALL',
      chargeTenantId: '',
      chargePeriod: '',
      onlyDebtors: false,
      ticketStatus: 'ALL',
      ticketPriority: 'ALL',
      userRole: 'ALL',
      userSearch: '',
      dirType: 'ALL',
      dirSearch: '',
      auditUser: '',
      auditAction: '',
      auditDateFrom: '',
      auditDateTo: ''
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
    this.lastRenderSignature = '';
    this.filters = this.defaultFilters();
    sessionStorage.setItem('malldocs_token', token);
    sessionStorage.setItem('malldocs_user', JSON.stringify(user));
  }

  clearSession() {
    this.token = null;
    this.user = null;
    this.conflictMessage = null;
    this.lastRenderSignature = '';
    this.filters = this.defaultFilters();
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