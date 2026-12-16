import {
  addDaysIso,
  addMonthsToIsoDate,
  closeModal,
  currentMonthIso,
  escapeHtml,
  formatBytes,
  formatDate,
  formatDateTime,
  formatMoney,
  openModal,
  roleTitle,
  showToast,
  statusLabel,
  todayIso,
  triggerTextDownload
} from '../views/ComponentsView.js';
import { renderWorkspaceView } from '../views/WorkspaceViews.js';

const MAX_MONEY_AMOUNT = 1000000000;
const MAX_AREA_SQM = 100000;
const MIN_CONTRACT_YEAR = 2000;
const MAX_CONTRACT_YEARS_AHEAD = 20;

/**
 * Главный контроллер клиентского приложения (слой Controller в клиентском MVC).
 */
export class AppController {
  constructor(state, api) {
    this.state = state;
    this.api = api;
    this.pollTimer = null;
    this.sessionTimer = null;
    this.ticketModalTimer = null;
    this.activeTicketModalId = null;
    this.activeTicketCommentCount = 0;
    this.activeTicketStatus = null;
    this.activePreviewObjectUrl = null;
    this.searchTimer = null;
    this.refreshSeq = 0;

    this.api.onUnauthorized = (msg) => this.handleSessionExpired(msg);
    this.api.onConnectivityChange = (online) => this.updateConnectivityPill(online);
  }

  init() {
    this.bindAuthEvents();
    this.bindShellEvents();

    document.getElementById('server-ip').value = this.state.serverIp;
    document.getElementById('server-port').value = this.state.serverPort;

    if (this.state.token && this.state.user) {
      this.enterWorkspace();
    }
  }

  closeAllModals() {
    this.stopTicketModalPolling();
    if (this.activePreviewObjectUrl) {
      URL.revokeObjectURL(this.activePreviewObjectUrl);
      this.activePreviewObjectUrl = null;
    }
    closeModal();
  }

  resetAuthFormFields() {
    const passInput = document.getElementById('password-input');
    const errBox = document.getElementById('login-error');
    if (passInput) passInput.value = '';
    if (errBox) {
      errBox.textContent = '';
      errBox.classList.add('hidden');
    }
  }

  updateConnectivityPill(online) {
    const pill = document.getElementById('conn-status-pill');
    if (!pill) return;
    pill.textContent = online ? 'Онлайн' : 'Нет связи';
    pill.classList.toggle('conn-online', online);
    pill.classList.toggle('conn-offline', !online);
  }

  handleSessionExpired(message) {
    if (!this.state.token) return;
    this.stopPolling();
    this.closeAllModals();
    this.state.clearSession();
    this.resetAuthFormFields();
    document.getElementById('app-shell').classList.add('hidden');
    document.getElementById('auth-screen').classList.remove('hidden');
    showToast(message || 'Сессия завершена. Выполните вход повторно.', true);
  }

  validateServerParams(ip, port) {
    const portNum = Number(port);
    if (!ip || !port || !Number.isInteger(portNum) || portNum < 1 || portNum > 65535) {
      return 'Укажите корректный адрес сервера и порт (от 1 до 65535).';
    }
    return null;
  }

  bindAuthEvents() {
    document.getElementById('ping-server-btn').addEventListener('click', async () => {
      const ip = document.getElementById('server-ip').value.trim();
      const port = document.getElementById('server-port').value.trim();
      const statusEl = document.getElementById('ping-status');

      const connErr = this.validateServerParams(ip, port);
      if (connErr) {
        statusEl.className = 'meta-line status-danger';
        statusEl.textContent = connErr;
        return;
      }

      this.state.setConnection(ip, port);
      statusEl.className = 'meta-line';
      statusEl.textContent = 'Проверка...';
      const started = performance.now();
      try {
        await this.api.sendCommand('PING');
        const elapsed = Math.max(1, Math.round(performance.now() - started));
        statusEl.className = 'meta-line status-ok';
        statusEl.textContent = `Сервер доступен (${elapsed} мс)`;
      } catch (err) {
        statusEl.className = 'meta-line status-danger';
        statusEl.textContent = 'Сервер недоступен';
      }
    });

    document.getElementById('login-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const ip = document.getElementById('server-ip').value.trim();
      const port = document.getElementById('server-port').value.trim();
      const login = document.getElementById('login-input').value.trim();
      const password = document.getElementById('password-input').value;
      const errBox = document.getElementById('login-error');
      errBox.classList.add('hidden');

      const connErr = this.validateServerParams(ip, port);
      if (connErr) {
        errBox.textContent = connErr;
        errBox.classList.remove('hidden');
        return;
      }
      if (!login || !password) {
        errBox.textContent = 'Заполните логин и пароль.';
        errBox.classList.remove('hidden');
        return;
      }

      this.state.setConnection(ip, port);
      try {
        const res = await this.api.sendCommand('LOGIN', { login, password });
        this.resetAuthFormFields();
        this.state.setSession(res.token, res.user);
        this.enterWorkspace();
      } catch (err) {
        errBox.textContent = err.message;
        errBox.classList.remove('hidden');
      }
    });
  }

  bindShellEvents() {
    document.getElementById('change-password-btn').addEventListener('click', () => {
      this.openChangePasswordModal();
    });

    document.getElementById('logout-btn').addEventListener('click', async () => {
      try {
        await this.api.sendCommand('LOGOUT');
      } catch (_) {
        // Игнорируем сетевую ошибку при выходе
      }
      this.stopPolling();
      this.closeAllModals();
      this.state.clearSession();
      this.resetAuthFormFields();
      document.getElementById('app-shell').classList.add('hidden');
      document.getElementById('auth-screen').classList.remove('hidden');
    });

    document.getElementById('refresh-btn').addEventListener('click', () => this.refreshActiveView(false, true));
    document.getElementById('conflict-reload-btn').addEventListener('click', () => {
      this.state.clearConflict();
      this.renderConflictBanner();
      this.refreshActiveView(false, true);
    });
    document.getElementById('notifications-btn').addEventListener('click', () => this.openNotificationsModal());
    document.getElementById('modal-close-btn').addEventListener('click', () => this.closeAllModals());
    document.getElementById('modal-backdrop').addEventListener('click', (e) => {
      if (e.target.id === 'modal-backdrop') this.closeAllModals();
    });
    document.addEventListener('keydown', (e) => {
      if (e.key === 'Escape' && !document.getElementById('modal-backdrop').classList.contains('hidden')) {
        this.closeAllModals();
      }
    });

    document.getElementById('sidebar-open-btn').addEventListener('click', () => {
      document.getElementById('sidebar').classList.add('open');
    });
    document.getElementById('sidebar-close-btn').addEventListener('click', () => {
      document.getElementById('sidebar').classList.remove('open');
    });

    const mainContent = document.getElementById('main-content');
    mainContent.addEventListener('click', (e) => this.handleContentClick(e));
    mainContent.addEventListener('change', (e) => this.handleFilterChange(e));
    mainContent.addEventListener('input', (e) => {
      const id = e.target.id;
      if (id === 'filter-tenant-search') {
        this.state.filters.tenantSearch = e.target.value;
        this.scheduleSearchRefresh();
      } else if (id === 'filter-contract-search') {
        this.state.filters.contractSearch = e.target.value;
        this.scheduleSearchRefresh();
      } else if (id === 'filter-doc-search') {
        this.state.filters.docSearch = e.target.value;
        this.scheduleSearchRefresh();
      } else if (id === 'filter-doc-contract') {
        this.state.filters.docContract = e.target.value;
        this.scheduleSearchRefresh();
      } else if (id === 'filter-user-search') {
        this.state.filters.userSearch = e.target.value;
        this.scheduleSearchRefresh();
      } else if (id === 'filter-dir-search') {
        this.state.filters.dirSearch = e.target.value;
        this.scheduleSearchRefresh();
      } else if (id === 'filter-audit-user') {
        this.state.filters.auditUser = e.target.value;
      } else if (id === 'filter-audit-action') {
        this.state.filters.auditAction = e.target.value;
      }
    });
    mainContent.addEventListener('keydown', (e) => {
      if (e.key === 'Enter' && (e.target.id === 'filter-audit-user' || e.target.id === 'filter-audit-action')) {
        e.preventDefault();
        this.state.filters.auditUser = document.getElementById('filter-audit-user')?.value.trim() || '';
        this.state.filters.auditAction = document.getElementById('filter-audit-action')?.value.trim() || '';
        this.refreshActiveView(false, true);
      }
    });
  }

  scheduleSearchRefresh() {
    if (this.searchTimer) {
      clearTimeout(this.searchTimer);
    }
    this.searchTimer = setTimeout(() => {
      this.searchTimer = null;
      this.refreshActiveView(false, true);
    }, 250);
  }

  async enterWorkspace() {
    document.getElementById('auth-screen').classList.add('hidden');
    document.getElementById('app-shell').classList.remove('hidden');
    document.getElementById('sidebar-user-name').textContent = this.state.user.fullName;
    document.getElementById('sidebar-user-role').textContent = roleTitle(this.state.user.role);
    this.updateConnectivityPill(true);

    this.state.activeView = 'dashboard';
    this.state.lastRenderSignature = '';
    this.renderNav();

    await this.loadDirectories();
    if (!this.state.token) return;

    await this.refreshActiveView(false, true);
    if (!this.state.token) return;

    try {
      await this.loadNotifications();
    } catch (_) {
      // Повторятся по таймеру
    }
    if (this.state.token) {
      this.startPolling();
    }
  }

  startPolling() {
    this.stopPolling();
    this.pollTimer = setInterval(async () => {
      if (!this.state.token) return;
      try {
        await this.loadNotifications();
        if (!this.state.token) return;
        await this.refreshActiveView(true, false);
      } catch (_) {
        // Тихое обновление при фоновом опросе
      }
    }, 15000);

    this.sessionTimer = setInterval(async () => {
      if (!this.state.token) return;
      try {
        await this.api.sendCommand('WHOAMI');
      } catch (_) {
        // При 401 ApiClient автоматически вызовет handleSessionExpired
      }
    }, 3000);
  }

  stopPolling() {
    if (this.pollTimer) {
      clearInterval(this.pollTimer);
      this.pollTimer = null;
    }
    if (this.sessionTimer) {
      clearInterval(this.sessionTimer);
      this.sessionTimer = null;
    }
    this.stopTicketModalPolling();
    if (this.searchTimer) {
      clearTimeout(this.searchTimer);
      this.searchTimer = null;
    }
  }

  startTicketModalPolling() {
    this.stopTicketModalPolling();
    this.ticketModalTimer = setInterval(async () => {
      if (!this.state.token || !this.activeTicketModalId) return;
      try {
        const list = await this.api.sendCommand('TICKET_LIST', {
          status: this.state.filters.ticketStatus,
          priority: this.state.filters.ticketPriority
        });
        if (!this.state.token || !this.activeTicketModalId) return;
        this.state.tickets = list || [];
        const tk = this.state.tickets.find(x => x.id === this.activeTicketModalId);
        if (!tk) {
          this.closeAllModals();
          showToast('Обращение было удалено', true);
          await this.refreshActiveView(false, true);
          return;
        }
        const comments = tk.comments || [];
        if (comments.length !== this.activeTicketCommentCount || tk.status !== this.activeTicketStatus) {
          this.activeTicketCommentCount = comments.length;
          this.activeTicketStatus = tk.status;
          this.updateOpenTicketThreadDom(tk);
        }
      } catch (_) {
        // Тихое обновление
      }
    }, 3000);
  }

  stopTicketModalPolling() {
    this.activeTicketModalId = null;
    this.activeTicketCommentCount = 0;
    this.activeTicketStatus = null;
    if (this.ticketModalTimer) {
      clearInterval(this.ticketModalTimer);
      this.ticketModalTimer = null;
    }
  }

  getNavItems() {
    const role = this.state.user?.role;
    const common = [{ id: 'dashboard', label: 'Обзор', section: 'Основное' }];
    if (role === 'TENANT') {
      return [
        ...common,
        { id: 'contracts', label: 'Мои договоры', section: 'Аренда' },
        { id: 'documents', label: 'Документы', section: 'Аренда' },
        { id: 'billing', label: 'Начисления и расчёты', section: 'Аренда' },
        { id: 'tickets', label: 'Мои обращения', section: 'Поддержка' }
      ];
    }
    const staffItems = [
      ...common,
      { id: 'tenants', label: 'Арендаторы', section: 'Операции ТРЦ' },
      { id: 'premises', label: 'Помещения', section: 'Операции ТРЦ' },
      { id: 'contracts', label: 'Договоры аренды', section: 'Операции ТРЦ' },
      { id: 'documents', label: 'Хранилище документов', section: 'Документооборот' },
      { id: 'billing', label: 'Начисления и платежи', section: 'Финансы' },
      { id: 'tickets', label: 'Обращения', section: 'Поддержка' },
      { id: 'reports', label: 'Отчёты (CSV)', section: 'Аналитика' }
    ];
    if (role === 'ADMIN') {
      return [
        ...staffItems,
        { id: 'users', label: 'Пользователи', section: 'Администрирование' },
        { id: 'directories', label: 'Справочники', section: 'Администрирование' },
        { id: 'audit', label: 'Журнал действий', section: 'Администрирование' },
        { id: 'backup', label: 'Резервные копии', section: 'Администрирование' }
      ];
    }
    return staffItems;
  }

  renderNav() {
    const items = this.getNavItems();
    const nav = document.getElementById('sidebar-nav');
    let lastSection = '';
    nav.innerHTML = items.map(item => {
      const header = item.section !== lastSection
        ? `<div class="nav-section-label">${escapeHtml(item.section)}</div>`
        : '';
      lastSection = item.section;
      return `
        ${header}
        <button type="button" class="nav-btn ${this.state.activeView === item.id ? 'active' : ''}" data-view="${item.id}">
          ${escapeHtml(item.label)}
        </button>
      `;
    }).join('');

    nav.querySelectorAll('.nav-btn').forEach(btn => {
      btn.addEventListener('click', () => {
        this.switchView(btn.dataset.view);
      });
    });
  }

  async switchView(viewId) {
    this.state.activeView = viewId;
    this.state.lastRenderSignature = '';
    document.getElementById('sidebar').classList.remove('open');
    this.renderNav();
    await this.refreshActiveView(false, true);
  }

  renderHeaderPrimaryAction() {
    const slot = document.getElementById('primary-action-slot');
    const role = this.state.user?.role;
    const view = this.state.activeView;
    const titles = {
      dashboard: 'Обзор показателей ТРЦ',
      tenants: 'Реестр арендаторов',
      premises: 'Реестр помещений и этажей',
      contracts: 'Договоры аренды',
      documents: 'Электронное хранилище документации',
      billing: 'Начисления и платежи',
      tickets: 'Обращения арендаторов',
      reports: 'Аналитические отчёты',
      users: 'Учётные записи пользователей',
      directories: 'Системные справочники',
      audit: 'Журнал действий пользователей',
      backup: 'Резервное копирование и восстановление'
    };
    document.getElementById('page-title').textContent = titles[view] || 'Обзор';

    let btnHtml = '';
    if (view === 'tenants' && role !== 'TENANT') btnHtml = '<button id="primary-cta" class="btn btn-primary btn-sm">Добавить арендатора</button>';
    if (view === 'premises' && role !== 'TENANT') btnHtml = '<button id="primary-cta" class="btn btn-primary btn-sm">Добавить помещение</button>';
    if (view === 'contracts' && role !== 'TENANT') btnHtml = '<button id="primary-cta" class="btn btn-primary btn-sm">Оформить договор</button>';
    if (view === 'documents') btnHtml = '<button id="primary-cta" class="btn btn-primary btn-sm">Загрузить документ</button>';
    if (view === 'billing' && role !== 'TENANT') {
      btnHtml = '<button id="batch-charge-btn" class="btn btn-outline btn-sm">Сформировать за месяц</button>'
              + '<button id="primary-cta" class="btn btn-primary btn-sm">Создать начисление</button>';
    }
    if (view === 'tickets') btnHtml = '<button id="primary-cta" class="btn btn-primary btn-sm">Новое обращение</button>';
    if (view === 'users' && role === 'ADMIN') btnHtml = '<button id="primary-cta" class="btn btn-primary btn-sm">Создать пользователя</button>';
    if (view === 'directories' && role === 'ADMIN') btnHtml = '<button id="primary-cta" class="btn btn-primary btn-sm">Добавить запись</button>';

    slot.innerHTML = btnHtml;
    const cta = document.getElementById('primary-cta');
    if (cta) {
      cta.addEventListener('click', () => this.handlePrimaryAction());
    }
    const batchBtn = document.getElementById('batch-charge-btn');
    if (batchBtn) {
      batchBtn.addEventListener('click', () => this.openBatchChargeModal());
    }
  }

  renderConflictBanner() {
    const banner = document.getElementById('conflict-banner');
    if (this.state.conflictMessage) {
      document.getElementById('conflict-message').textContent = this.state.conflictMessage;
      banner.classList.remove('hidden');
    } else {
      banner.classList.add('hidden');
    }
  }

  async loadDirectories() {
    try {
      this.state.directories = await this.api.sendCommand('DIRECTORY_LIST', {});
    } catch (_) {
      this.state.directories = [];
    }
  }

  async loadNotifications() {
    const list = await this.api.sendCommand('NOTIFICATION_LIST', {});
    this.state.notifications = list || [];
    const unread = this.state.notifications.filter(n => !n.read).length;
    document.getElementById('notif-unread-count').textContent = String(unread);
  }

  buildViewSignature(v) {
    const payload = {
      v,
      filters: this.state.filters,
      premiseMode: this.state.premiseDisplayMode,
      selectedFloor: this.state.selectedFloor,
      data: v === 'dashboard' ? this.state.summary
        : v === 'tenants' ? this.state.tenants
        : v === 'premises' ? { premises: this.state.premises, contracts: this.state.contracts }
        : v === 'contracts' ? this.state.contracts
        : v === 'documents' ? { docs: this.state.documents, tenants: this.state.tenants }
        : v === 'billing' ? { charges: this.state.charges, tenants: this.state.tenants }
        : v === 'tickets' ? this.state.tickets
        : v === 'reports' ? this.state.reportPreview
        : v === 'users' ? this.state.users
        : v === 'directories' ? this.state.filteredDirectories
        : v === 'audit' ? this.state.auditLogs
        : v === 'backup' ? this.state.backups
        : null
    };
    return JSON.stringify(payload);
  }

  async refreshActiveView(silent = false, forceRender = false) {
    this.renderHeaderPrimaryAction();
    this.renderConflictBanner();
    const seq = ++this.refreshSeq;
    const v = this.state.activeView;

    if (silent && v === 'reports') {
      return;
    }

    try {
      if (v === 'dashboard') {
        this.state.summary = await this.api.sendCommand('DASHBOARD_SUMMARY');
      } else if (v === 'tenants') {
        this.state.tenants = await this.api.sendCommand('TENANT_LIST', {
          search: this.state.filters.tenantSearch,
          category: this.state.filters.tenantCategory,
          status: this.state.filters.tenantStatus
        });
      } else if (v === 'premises') {
        const isTenant = this.state.user?.role === 'TENANT';
        const [premises, contracts] = await Promise.all([
          this.api.sendCommand('PREMISE_LIST', { status: this.state.filters.premiseStatus }),
          isTenant ? Promise.resolve([]) : this.api.sendCommand('CONTRACT_LIST', { status: 'ACTIVE' })
        ]);
        this.state.premises = premises || [];
        if (!isTenant) this.state.contracts = contracts || [];
      } else if (v === 'contracts') {
        this.state.contracts = await this.api.sendCommand('CONTRACT_LIST', {
          status: this.state.filters.contractStatus,
          search: this.state.filters.contractSearch
        });
      } else if (v === 'documents') {
        const isTenant = this.state.user?.role === 'TENANT';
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
        this.state.documents = docs;
        if (!isTenant) this.state.tenants = tenants;
      } else if (v === 'billing') {
        const isTenant = this.state.user?.role === 'TENANT';
        const [charges, tenants] = await Promise.all([
          this.api.sendCommand('CHARGE_LIST', {
            status: this.state.filters.chargeStatus,
            period: this.state.filters.chargePeriod || null,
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
      } else if (v === 'users') {
        this.state.users = await this.api.sendCommand('USER_LIST', {
          role: this.state.filters.userRole,
          search: this.state.filters.userSearch
        });
      } else if (v === 'directories') {
        await this.loadDirectories();
        this.state.filteredDirectories = await this.api.sendCommand('DIRECTORY_LIST', {
          dirType: this.state.filters.dirType,
          search: this.state.filters.dirSearch
        });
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

      if (seq !== this.refreshSeq || !this.state.token || this.state.activeView !== v) {
        return;
      }

      const nextSignature = this.buildViewSignature(v);
      const mainContent = document.getElementById('main-content');
      const activeEl = document.activeElement;
      const isEditingControl = activeEl && mainContent.contains(activeEl) && ['INPUT', 'SELECT', 'TEXTAREA'].includes(activeEl.tagName);

      if (silent && !forceRender) {
        if (nextSignature === this.state.lastRenderSignature || isEditingControl) {
          return;
        }
      }

      const activeId = activeEl?.id || null;
      const selStart = activeEl && 'selectionStart' in activeEl ? activeEl.selectionStart : null;
      const selEnd = activeEl && 'selectionEnd' in activeEl ? activeEl.selectionEnd : null;

      mainContent.innerHTML = renderWorkspaceView(this.state);
      this.state.lastRenderSignature = nextSignature;

      if (activeId) {
        const restored = document.getElementById(activeId);
        if (restored) {
          restored.focus();
          if (selStart !== null && selEnd !== null && typeof restored.setSelectionRange === 'function') {
            restored.setSelectionRange(selStart, selEnd);
          }
        }
      }
    } catch (err) {
      if (!silent) {
        showToast(err.message, true);
        this.renderConflictBanner();
      }
    }
  }

  handleFilterChange(e) {
    const id = e.target.id;
    if (id === 'filter-tenant-category') { this.state.filters.tenantCategory = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-tenant-status') { this.state.filters.tenantStatus = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-premise-status') { this.state.filters.premiseStatus = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-premise-floor') {
      this.state.filters.premiseFloor = e.target.value;
      document.getElementById('main-content').innerHTML = renderWorkspaceView(this.state);
      this.state.lastRenderSignature = this.buildViewSignature('premises');
    }
    if (id === 'filter-contract-status') { this.state.filters.contractStatus = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-doc-type') { this.state.filters.docType = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-doc-tenant') { this.state.filters.docTenantId = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-doc-from') { this.state.filters.docDateFrom = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-doc-to') { this.state.filters.docDateTo = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-charge-period') { this.state.filters.chargePeriod = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-charge-tenant') { this.state.filters.chargeTenantId = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-charge-status') { this.state.filters.chargeStatus = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-only-debtors') { this.state.filters.onlyDebtors = e.target.checked; this.refreshActiveView(false, true); }
    if (id === 'filter-ticket-status') { this.state.filters.ticketStatus = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-ticket-priority') { this.state.filters.ticketPriority = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-user-role') { this.state.filters.userRole = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-dir-type') { this.state.filters.dirType = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-audit-from') { this.state.filters.auditDateFrom = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-audit-to') { this.state.filters.auditDateTo = e.target.value; this.refreshActiveView(false, true); }
  }

  async handleContentClick(e) {
    if (e.target.id === 'apply-audit-filter-btn') {
      this.state.filters.auditUser = document.getElementById('filter-audit-user').value.trim();
      this.state.filters.auditAction = document.getElementById('filter-audit-action').value.trim();
      this.state.filters.auditDateFrom = document.getElementById('filter-audit-from').value;
      this.state.filters.auditDateTo = document.getElementById('filter-audit-to').value;
      await this.refreshActiveView(false, true);
      return;
    }

    const btn = e.target.closest('[data-action]');
    if (!btn) return;
    const action = btn.dataset.action;
    const id = btn.dataset.id ? Number(btn.dataset.id) : null;

    if (action === 'premise-mode') {
      this.state.premiseDisplayMode = btn.dataset.mode;
      document.getElementById('main-content').innerHTML = renderWorkspaceView(this.state);
      this.state.lastRenderSignature = this.buildViewSignature('premises');
    } else if (action === 'select-floor') {
      this.state.selectedFloor = Number(btn.dataset.floor);
      document.getElementById('main-content').innerHTML = renderWorkspaceView(this.state);
      this.state.lastRenderSignature = this.buildViewSignature('premises');
    } else if (action === 'profile-tenant') {
      await this.openTenantProfileModal(id);
    } else if (action === 'edit-tenant') {
      const t = this.state.tenants.find(x => x.id === id);
      if (t) this.openTenantModal(t);
    } else if (action === 'delete-tenant') {
      const t = this.state.tenants.find(x => x.id === id);
      this.openConfirmModal(
        'Удаление арендатора',
        `Удалить карточку организации «${t?.organizationName || '#' + id}»?`,
        'Удалить',
        () => this.deleteTenant(id)
      );
    } else if (action === 'edit-premise') {
      const p = this.state.premises.find(x => x.id === id);
      if (p) this.openPremiseModal(p);
    } else if (action === 'renew-contract') {
      const c = this.state.contracts.find(x => x.id === id);
      if (c) this.openRenewContractModal(c);
    } else if (action === 'edit-contract') {
      const c = this.state.contracts.find(x => x.id === id);
      if (c) this.openEditContractModal(c);
    } else if (action === 'terminate-contract') {
      const c = this.state.contracts.find(x => x.id === id);
      if (c) {
        this.openConfirmModal(
          'Расторжение договора',
          `Расторгнуть договор ${c.contractNumber} (${c.tenantName}) и освободить помещение №${c.premiseNumber}?`,
          'Расторгнуть договор',
          () => this.terminateContract(c)
        );
      }
    } else if (action === 'delete-contract') {
      const c = this.state.contracts.find(x => x.id === id);
      if (c) {
        this.openConfirmModal(
          'Удаление договора',
          `Удалить договор ${c.contractNumber} (${c.tenantName})? Действие необратимо.`,
          'Удалить',
          () => this.deleteContract(c.id)
        );
      }
    } else if (action === 'preview-doc') {
      await this.previewDocument(id);
    } else if (action === 'download-doc') {
      await this.downloadDocument(id);
    } else if (action === 'versions-doc') {
      await this.openVersionsModal(id);
    } else if (action === 'new-version-doc') {
      const doc = this.state.documents.find(x => x.id === id);
      if (doc) await this.openUploadDocumentModal(doc);
    } else if (action === 'edit-doc-meta') {
      const doc = this.state.documents.find(x => x.id === id);
      if (doc) await this.openEditDocumentMetaModal(doc);
    } else if (action === 'delete-doc') {
      const doc = this.state.documents.find(x => x.id === id);
      this.openConfirmModal(
        'Удаление документа',
        `Удалить документ «${doc?.title || '#' + id}» и все его версии с сервера?`,
        'Удалить',
        () => this.deleteDocument(id)
      );
    } else if (action === 'invoice-charge') {
      await this.openInvoiceModal(id);
    } else if (action === 'payment-history') {
      await this.openPaymentHistoryModal(id);
    } else if (action === 'record-payment') {
      const cp = this.state.charges.find(x => x.id === id);
      if (cp) this.openPaymentModal(cp);
    } else if (action === 'open-ticket') {
      const tk = this.state.tickets.find(x => x.id === id);
      if (tk) this.openTicketThreadModal(tk);
    } else if (action === 'edit-ticket-status') {
      const tk = this.state.tickets.find(x => x.id === id);
      if (tk) this.openTicketStatusModal(tk);
    } else if (action === 'delete-ticket') {
      const tk = this.state.tickets.find(x => x.id === id);
      this.openConfirmModal(
        'Удаление обращения',
        `Удалить обращение #${id} «${tk?.subject || ''}» и всю переписку по нему?`,
        'Удалить',
        () => this.deleteTicket(id)
      );
    } else if (action === 'preview-report') {
      await this.previewReport(btn.dataset.report);
    } else if (action === 'export-csv') {
      await this.exportCsv(btn.dataset.report);
    } else if (action === 'export-audit-csv') {
      await this.exportAuditCsv();
    } else if (action === 'edit-user') {
      const u = this.state.users.find(x => x.id === id);
      if (u) await this.openUserModal(u);
    } else if (action === 'toggle-block-user') {
      const u = this.state.users.find(x => x.id === id);
      if (u) await this.toggleBlockUser(u);
    } else if (action === 'delete-user') {
      const u = this.state.users.find(x => x.id === id);
      this.openConfirmModal(
        'Удаление пользователя',
        `Удалить учётную запись «${u?.login || '#' + id}»? Действие необратимо.`,
        'Удалить',
        () => this.deleteUser(id)
      );
    } else if (action === 'edit-directory') {
      const source = this.state.filteredDirectories.length ? this.state.filteredDirectories : this.state.directories;
      const d = source.find(x => x.id === id) || this.state.directories.find(x => x.id === id);
      if (d) this.openDirectoryModal(d);
    } else if (action === 'delete-directory') {
      const source = this.state.filteredDirectories.length ? this.state.filteredDirectories : this.state.directories;
      const d = source.find(x => x.id === id) || this.state.directories.find(x => x.id === id);
      this.openConfirmModal(
        'Удаление записи справочника',
        `Удалить элемент справочника «${d?.name || '#' + id}»?`,
        'Удалить',
        () => this.deleteDirectory(id)
      );
    } else if (action === 'create-backup') {
      await this.createBackup();
    } else if (action === 'restore-backup') {
      await this.restoreBackup();
    } else if (action === 'download-server-backup') {
      await this.downloadServerBackup(btn.dataset.file);
    } else if (action === 'restore-server-backup') {
      const fileName = btn.dataset.file;
      this.openConfirmModal(
        'Восстановление из серверной копии',
        `Восстановить данные из файла «${fileName}»? Существующие записи с совпадающими идентификаторами будут обновлены.`,
        'Восстановить',
        () => this.restoreServerBackup(fileName)
      );
    }
  }

  openConfirmModal(title, message, confirmLabel, onConfirm) {
    this.stopTicketModalPolling();
    const body = openModal(title, `
      <div class="form-stack">
        <p style="margin:0;">${escapeHtml(message)}</p>
        <div style="display:flex; justify-content:flex-end; gap:10px; margin-top:8px;">
          <button type="button" id="confirm-cancel-btn" class="btn btn-outline btn-sm">Отмена</button>
          <button type="button" id="confirm-ok-btn" class="btn btn-danger btn-sm">${escapeHtml(confirmLabel)}</button>
        </div>
      </div>
    `);
    body.querySelector('#confirm-cancel-btn').addEventListener('click', () => this.closeAllModals());
    body.querySelector('#confirm-ok-btn').addEventListener('click', async () => {
      this.closeAllModals();
      await onConfirm();
    });
  }

  async handlePrimaryAction() {
    const v = this.state.activeView;
    if (v === 'tenants') this.openTenantModal(null);
    if (v === 'premises') this.openPremiseModal(null);
    if (v === 'contracts') await this.openCreateContractModal();
    if (v === 'documents') await this.openUploadDocumentModal(null);
    if (v === 'billing') await this.openCreateChargeModal();
    if (v === 'tickets') await this.openCreateTicketModal();
    if (v === 'users') await this.openUserModal(null);
    if (v === 'directories') this.openDirectoryModal(null);
  }

  openChangePasswordModal() {
    this.stopTicketModalPolling();
    const body = openModal('Смена пароля учётной записи', `
      <form id="change-password-form" class="form-stack">
        <div class="field"><label>Текущий пароль</label><input name="currentPassword" type="password" required autocomplete="current-password" /></div>
        <div class="field"><label>Новый пароль (от 6 символов)</label><input name="newPassword" type="password" minlength="6" required autocomplete="new-password" /></div>
        <div class="field"><label>Повторите новый пароль</label><input name="confirmPassword" type="password" minlength="6" required autocomplete="new-password" /></div>
        <button type="submit" class="btn btn-primary">Обновить пароль</button>
      </form>
    `);
    body.querySelector('#change-password-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      const currentPassword = fd.get('currentPassword');
      const newPassword = String(fd.get('newPassword') || '').trim();
      const confirmPassword = String(fd.get('confirmPassword') || '').trim();
      if (newPassword.length < 6) {
        showToast('Новый пароль должен содержать не менее 6 символов', true);
        return;
      }
      if (newPassword !== confirmPassword) {
        showToast('Новые пароли не совпадают', true);
        return;
      }
      if (newPassword === currentPassword) {
        showToast('Новый пароль должен отличаться от текущего', true);
        return;
      }
      try {
        await this.api.sendCommand('AUTH_CHANGE_PASSWORD', { currentPassword, newPassword });
        showToast('Пароль успешно изменён');
        this.closeAllModals();
      } catch (err) {
        showToast(err.message, true);
      }
    });
  }

  async openTenantProfileModal(tenantId) {
    this.stopTicketModalPolling();
    try {
      const profile = await this.api.sendCommand('TENANT_PROFILE', { id: tenantId });
      const t = profile.tenant;
      const st = statusLabel(t.status);
      const contracts = profile.contracts || [];
      const docs = profile.documents || [];
      const charges = profile.charges || [];
      const tickets = profile.tickets || [];

      openModal(`Профиль арендатора: ${t.organizationName}`, `
        <div class="form-stack">
          <div class="surface-card" style="padding:14px;">
            <div style="display:flex; justify-content:space-between; align-items:center; gap:10px;">
              <strong>${escapeHtml(t.organizationName)}</strong>
              <span class="status-text ${st.cls}">${st.text}</span>
            </div>
            <div class="meta-line" style="margin-top:6px;">
              ИНН: <span class="mono">${escapeHtml(t.inn)}</span>${t.kpp ? ` · КПП: <span class="mono">${escapeHtml(t.kpp)}</span>` : ''} · Категория: ${escapeHtml(t.businessCategory)}
            </div>
            <div class="meta-line" style="margin-top:4px;">
              Контакт: ${escapeHtml(t.contactPerson)} · ${escapeHtml(t.phone)} · ${escapeHtml(t.email)}
            </div>
          </div>

          <div class="kpi-grid grid-3" style="margin-bottom:4px;">
            <div class="surface-card">
              <div class="kpi-label">Всего начислено</div>
              <div class="kpi-value" style="font-size:18px;">${formatMoney(profile.totalCharged)}</div>
            </div>
            <div class="surface-card">
              <div class="kpi-label">Оплачено</div>
              <div class="kpi-value" style="font-size:18px;">${formatMoney(profile.totalPaid)}</div>
            </div>
            <div class="surface-card">
              <div class="kpi-label">Задолженность</div>
              <div class="kpi-value" style="font-size:18px;">${formatMoney(profile.totalDebt)}</div>
            </div>
          </div>

          <div class="profile-section">
            <h4>Договоры (${contracts.length})</h4>
            ${contracts.length === 0 ? '<div class="meta-line">Договоры отсутствуют.</div>' : `
              <div class="table-wrap"><table>
                <thead><tr><th>Номер</th><th>Помещение</th><th>Срок</th><th class="num-col">Плата/мес</th><th>Статус</th></tr></thead>
                <tbody>
                  ${contracts.map(c => `<tr>
                    <td class="mono">${escapeHtml(c.contractNumber)}</td>
                    <td>№${escapeHtml(c.premiseNumber)} (${c.premiseFloor} эт.)</td>
                    <td class="mono">${escapeHtml(c.startDate)} — ${escapeHtml(c.endDate)}</td>
                    <td class="num-col">${formatMoney(c.monthlyRent)}</td>
                    <td><span class="status-text ${statusLabel(c.status).cls}">${statusLabel(c.status).text}</span></td>
                  </tr>`).join('')}
                </tbody>
              </table></div>
            `}
          </div>

          <div class="profile-section">
            <h4>Начисления (${charges.length}) · Документы (${docs.length}) · Обращения (${tickets.length})</h4>
            <div class="meta-line">
              Последние документы: ${docs.slice(0, 3).map(d => escapeHtml(d.title)).join(', ') || 'нет'}
            </div>
            <div class="meta-line" style="margin-top:4px;">
              Активные обращения: ${tickets.filter(tk => tk.status === 'OPEN' || tk.status === 'IN_PROGRESS').length}
            </div>
          </div>
        </div>
      `, { wide: true });
    } catch (err) {
      showToast(err.message, true);
    }
  }

  openTenantModal(tenant) {
    this.stopTicketModalPolling();
    const isEdit = Boolean(tenant);
    const cats = this.state.directories.filter(
      d => d.dirType === 'BUSINESS_CATEGORY' && (d.active !== false || d.name === tenant?.businessCategory)
    );
    const body = openModal(isEdit ? 'Редактирование арендатора' : 'Новый арендатор', `
      <form id="tenant-form" class="form-stack">
        <div class="field"><label>Наименование организации</label><input name="organizationName" required value="${escapeHtml(tenant?.organizationName || '')}" /></div>
        <div class="form-row-2">
          <div class="field"><label>ИНН</label><input name="inn" required pattern="\\d{10}|\\d{12}" title="10 или 12 цифр" value="${escapeHtml(tenant?.inn || '')}" /></div>
          <div class="field"><label>КПП</label><input name="kpp" pattern="(\\d{9})?" title="9 цифр или пусто" value="${escapeHtml(tenant?.kpp || '')}" /></div>
        </div>
        <div class="field"><label>Контактное лицо</label><input name="contactPerson" required value="${escapeHtml(tenant?.contactPerson || '')}" /></div>
        <div class="form-row-2">
          <div class="field"><label>Телефон</label><input name="phone" type="tel" required placeholder="+7 (812) 123-45-67" value="${escapeHtml(tenant?.phone || '')}" /></div>
          <div class="field"><label>E-mail</label><input name="email" type="email" required value="${escapeHtml(tenant?.email || '')}" /></div>
        </div>
        <div class="form-row-2">
          <div class="field"><label>Категория бизнеса</label>
            <select name="businessCategory">
              ${cats.map(c => `<option value="${escapeHtml(c.name)}" ${tenant?.businessCategory === c.name ? 'selected' : ''}>${escapeHtml(c.name)}</option>`).join('')}
            </select>
          </div>
          <div class="field"><label>Статус</label>
            <select name="status">
              <option value="ACTIVE" ${tenant?.status !== 'ARCHIVED' ? 'selected' : ''}>Активный</option>
              <option value="ARCHIVED" ${tenant?.status === 'ARCHIVED' ? 'selected' : ''}>В архиве</option>
            </select>
          </div>
        </div>
        <button type="submit" class="btn btn-primary">${isEdit ? 'Сохранить изменения' : 'Создать арендатора'}</button>
      </form>
    `);
    body.querySelector('#tenant-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      const payload = Object.fromEntries(fd.entries());
      const inn = String(payload.inn || '').trim();
      const kpp = String(payload.kpp || '').trim();
      const email = String(payload.email || '').trim();
      const phone = String(payload.phone || '').trim();
      const phoneDigits = phone.replace(/\D/g, '');
      if (!/^\d{10}$|^\d{12}$/.test(inn)) {
        showToast('ИНН должен содержать 10 (юр. лицо) или 12 (ИП) цифр', true);
        return;
      }
      if (kpp && !/^\d{9}$/.test(kpp)) {
        showToast('КПП должен содержать 9 цифр', true);
        return;
      }
      if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
        showToast('Укажите корректный адрес электронной почты', true);
        return;
      }
      if (!/^\+?[\d\s\-()]{7,25}$/.test(phone) || phoneDigits.length < 10 || phoneDigits.length > 15) {
        showToast('Некорректный номер телефона. Укажите 10–15 цифр (например, +7 (812) 123-45-67)', true);
        return;
      }
      try {
        if (isEdit) {
          payload.id = tenant.id;
          payload.version = tenant.version;
          await this.api.sendCommand('TENANT_UPDATE', payload);
          showToast('Карточка арендатора обновлена');
        } else {
          await this.api.sendCommand('TENANT_CREATE', payload);
          showToast('Арендатор добавлен');
        }
        this.closeAllModals();
        await this.refreshActiveView(false, true);
      } catch (err) {
        showToast(err.message, true);
        this.renderConflictBanner();
      }
    });
  }

  async deleteTenant(id) {
    try {
      await this.api.sendCommand('TENANT_DELETE', { id });
      showToast('Арендатор удалён');
      await this.refreshActiveView(false, true);
    } catch (err) {
      showToast(err.message, true);
    }
  }

  openPremiseModal(premise) {
    this.stopTicketModalPolling();
    const isEdit = Boolean(premise);
    const purposes = this.state.directories.filter(
      d => d.dirType === 'PREMISE_PURPOSE' && (d.active !== false || d.name === premise?.purpose)
    );
    const body = openModal(isEdit ? `Помещение №${premise.roomNumber}` : 'Новое помещение', `
      <form id="premise-form" class="form-stack">
        <div class="form-row-2">
          <div class="field"><label>Номер помещения</label><input name="roomNumber" required value="${escapeHtml(premise?.roomNumber || '')}" /></div>
          <div class="field"><label>Этаж</label><input name="floor" type="number" min="1" max="50" required value="${premise?.floor ?? 1}" /></div>
        </div>
        <div class="form-row-2">
          <div class="field"><label>Площадь, м²</label><input name="areaSqm" type="number" step="0.1" min="0.1" max="${MAX_AREA_SQM}" required value="${premise?.areaSqm ?? ''}" /></div>
          <div class="field"><label>Ставка за м², ₽</label><input name="baseRatePerSqm" type="number" step="0.01" min="0" max="${MAX_MONEY_AMOUNT}" required value="${premise?.baseRatePerSqm ?? ''}" /></div>
        </div>
        <div class="form-row-2">
          <div class="field"><label>Назначение</label>
            <select name="purpose">
              ${purposes.map(p => `<option value="${escapeHtml(p.name)}" ${premise?.purpose === p.name ? 'selected' : ''}>${escapeHtml(p.name)}</option>`).join('')}
            </select>
          </div>
          <div class="field"><label>Статус</label>
            <select name="status">
              <option value="FREE" ${premise?.status === 'FREE' ? 'selected' : ''}>Свободно</option>
              <option value="OCCUPIED" ${premise?.status === 'OCCUPIED' ? 'selected' : ''}>Занято</option>
              <option value="MAINTENANCE" ${premise?.status === 'MAINTENANCE' ? 'selected' : ''}>На ремонте</option>
            </select>
          </div>
        </div>
        <button type="submit" class="btn btn-primary">${isEdit ? 'Сохранить' : 'Добавить помещение'}</button>
      </form>
    `);
    body.querySelector('#premise-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      const area = Number(fd.get('areaSqm'));
      const rate = Number(fd.get('baseRatePerSqm'));
      const monthly = Math.round(area * rate * 100) / 100;
      if (!(area > 0) || area > MAX_AREA_SQM) {
        showToast('Площадь должна быть от 0.1 до 100 000 м²', true);
        return;
      }
      if (!Number.isFinite(rate) || rate < 0 || rate > MAX_MONEY_AMOUNT || monthly > MAX_MONEY_AMOUNT) {
        showToast('Арендная ставка или итоговая месячная плата не должна превышать 1 000 000 000 ₽', true);
        return;
      }
      const payload = {
        roomNumber: fd.get('roomNumber'),
        floor: Number(fd.get('floor')),
        areaSqm: area,
        baseRatePerSqm: rate,
        monthlyRate: monthly,
        purpose: fd.get('purpose'),
        status: fd.get('status')
      };
      try {
        if (isEdit) {
          payload.id = premise.id;
          payload.version = premise.version;
          await this.api.sendCommand('PREMISE_UPDATE', payload);
          showToast('Помещение обновлено');
        } else {
          await this.api.sendCommand('PREMISE_CREATE', payload);
          showToast('Помещение добавлено');
        }
        this.closeAllModals();
        await this.refreshActiveView(false, true);
      } catch (err) {
        showToast(err.message, true);
        this.renderConflictBanner();
      }
    });
  }

  validateContractDateInputs(startDate, endDate) {
    const maxYear = new Date().getFullYear() + MAX_CONTRACT_YEARS_AHEAD;
    const startYear = Number(String(startDate || '').slice(0, 4));
    const endYear = Number(String(endDate || '').slice(0, 4));
    if (!Number.isFinite(startYear) || startYear < MIN_CONTRACT_YEAR) {
      return `Год начала договора не может быть раньше ${MIN_CONTRACT_YEAR}`;
    }
    if (!Number.isFinite(endYear) || endYear > maxYear) {
      return `Год окончания аренды не может превышать ${maxYear} (максимальный срок — ${MAX_CONTRACT_YEARS_AHEAD} лет)`;
    }
    if (endDate < startDate) {
      return 'Дата окончания не может быть раньше даты начала';
    }
    return null;
  }

  async openCreateContractModal() {
    this.stopTicketModalPolling();
    try {
      const [tenants, premises] = await Promise.all([
        this.api.sendCommand('TENANT_LIST', { status: 'ACTIVE' }),
        this.api.sendCommand('PREMISE_LIST', { status: 'FREE' })
      ]);
      if (!tenants.length || !premises.length) {
        showToast(!tenants.length ? 'Нет активных арендаторов для оформления договора' : 'Нет свободных помещений для аренды', true);
        return;
      }
      const defaultRent = premises[0].monthlyRate;
      const startDef = todayIso();
      const endDef = addDaysIso(364);
      const minDate = `${MIN_CONTRACT_YEAR}-01-01`;
      const maxDate = `${new Date().getFullYear() + MAX_CONTRACT_YEARS_AHEAD}-12-31`;
      const body = openModal('Оформление договора аренды', `
        <form id="contract-form" class="form-stack">
          <div class="field"><label>Номер договора</label><input name="contractNumber" required placeholder="ДА-2026/015" /></div>
          <div class="field"><label>Арендатор</label>
            <select name="tenantId" required>
              ${tenants.map(t => `<option value="${t.id}">${escapeHtml(t.organizationName)}</option>`).join('')}
            </select>
          </div>
          <div class="field"><label>Свободное помещение</label>
            <select name="premiseId" required>
              ${premises.map(p => `<option value="${p.id}" data-rate="${p.monthlyRate}">№${escapeHtml(p.roomNumber)} (${p.floor} эт., ${p.areaSqm} м² — ${p.monthlyRate} ₽)</option>`).join('')}
            </select>
          </div>
          <div class="form-row-2">
            <div class="field"><label>Дата начала</label><input name="startDate" type="date" min="${minDate}" max="${maxDate}" required value="${startDef}" /></div>
            <div class="field"><label>Дата окончания</label><input name="endDate" type="date" min="${minDate}" max="${maxDate}" required value="${endDef}" /></div>
          </div>
          <div class="field"><label>Ежемесячная арендная плата, ₽</label><input name="monthlyRent" type="number" step="0.01" min="0.01" max="${MAX_MONEY_AMOUNT}" required value="${defaultRent}" /></div>
          <div class="field"><label>Порядок расчётов</label><input name="paymentTerms" required value="Предоплата до 5 числа каждого месяца" /></div>
          <button type="submit" class="btn btn-primary">Оформить договор</button>
        </form>
      `);
      const premiseSelect = body.querySelector('[name="premiseId"]');
      const rentInput = body.querySelector('[name="monthlyRent"]');
      premiseSelect.addEventListener('change', () => {
        const selected = premiseSelect.options[premiseSelect.selectedIndex];
        if (selected?.dataset?.rate) {
          rentInput.value = selected.dataset.rate;
        }
      });
      body.querySelector('#contract-form').addEventListener('submit', async (e) => {
        e.preventDefault();
        const fd = new FormData(e.target);
        const startDate = fd.get('startDate');
        const endDate = fd.get('endDate');
        const monthlyRent = Number(fd.get('monthlyRent'));
        const dateErr = this.validateContractDateInputs(startDate, endDate);
        if (dateErr) {
          showToast(dateErr, true);
          return;
        }
        if (!(monthlyRent > 0) || !Number.isFinite(monthlyRent) || monthlyRent > MAX_MONEY_AMOUNT) {
          showToast('Арендная плата должна быть от 0.01 до 1 000 000 000 ₽', true);
          return;
        }
        try {
          await this.api.sendCommand('CONTRACT_CREATE', {
            contractNumber: fd.get('contractNumber'),
            tenantId: Number(fd.get('tenantId')),
            premiseId: Number(fd.get('premiseId')),
            startDate,
            endDate,
            monthlyRent,
            paymentTerms: fd.get('paymentTerms'),
            status: 'ACTIVE'
          });
          showToast('Договор аренды оформлен');
          this.closeAllModals();
          await this.refreshActiveView(false, true);
        } catch (err) {
          showToast(err.message, true);
        }
      });
    } catch (err) {
      showToast(err.message, true);
    }
  }

  openRenewContractModal(contract) {
    this.stopTicketModalPolling();
    const minDate = `${MIN_CONTRACT_YEAR}-01-01`;
    const maxDate = `${new Date().getFullYear() + MAX_CONTRACT_YEARS_AHEAD}-12-31`;
    const defaultNewEnd = addMonthsToIsoDate(contract.endDate, 12);

    const body = openModal(`Продление договора ${contract.contractNumber}`, `
      <form id="contract-renew-form" class="form-stack">
        <div class="meta-line">
          Арендатор: <strong>${escapeHtml(contract.tenantName)}</strong> · Помещение №${escapeHtml(contract.premiseNumber)} · Текущий срок окончания: <strong class="mono">${escapeHtml(contract.endDate)}</strong>
        </div>
        <div style="display:flex; gap:8px; flex-wrap:wrap;">
          <button type="button" class="btn btn-outline btn-sm" data-renew-months="6">+6 мес.</button>
          <button type="button" class="btn btn-outline btn-sm" data-renew-months="12">+1 год</button>
          <button type="button" class="btn btn-outline btn-sm" data-renew-months="24">+2 года</button>
        </div>
        <div class="field"><label>Новая дата окончания</label><input id="renew-end-date" name="newEndDate" type="date" min="${minDate}" max="${maxDate}" required value="${defaultNewEnd}" /></div>
        <div class="field"><label>Ежемесячная арендная плата, ₽</label><input name="monthlyRent" type="number" step="0.01" min="0.01" max="${MAX_MONEY_AMOUNT}" required value="${contract.monthlyRent}" /></div>
        <div class="field"><label>Порядок расчётов</label><input name="paymentTerms" required value="${escapeHtml(contract.paymentTerms)}" /></div>
        <button type="submit" class="btn btn-primary">Продлить договор</button>
      </form>
    `);

    const endInput = body.querySelector('#renew-end-date');
    body.querySelectorAll('[data-renew-months]').forEach(btn => {
      btn.addEventListener('click', () => {
        endInput.value = addMonthsToIsoDate(contract.endDate, Number(btn.dataset.renewMonths));
      });
    });

    body.querySelector('#contract-renew-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      const newEndDate = fd.get('newEndDate');
      const monthlyRent = Number(fd.get('monthlyRent'));
      const dateErr = this.validateContractDateInputs(contract.startDate, newEndDate);
      if (dateErr) {
        showToast(dateErr, true);
        return;
      }
      if (newEndDate <= contract.endDate) {
        showToast(`Новая дата окончания должна быть позже текущей (${contract.endDate})`, true);
        return;
      }
      if (!(monthlyRent > 0) || monthlyRent > MAX_MONEY_AMOUNT) {
        showToast('Арендная плата должна быть от 0.01 до 1 000 000 000 ₽', true);
        return;
      }
      try {
        await this.api.sendCommand('CONTRACT_RENEW', {
          id: contract.id,
          version: contract.version,
          newEndDate,
          monthlyRent,
          paymentTerms: fd.get('paymentTerms')
        });
        showToast(`Договор ${contract.contractNumber} продлён до ${newEndDate}`);
        this.closeAllModals();
        await this.refreshActiveView(false, true);
      } catch (err) {
        showToast(err.message, true);
        this.renderConflictBanner();
      }
    });
  }

  openEditContractModal(contract) {
    this.stopTicketModalPolling();
    const minDate = `${MIN_CONTRACT_YEAR}-01-01`;
    const maxDate = `${new Date().getFullYear() + MAX_CONTRACT_YEARS_AHEAD}-12-31`;
    const body = openModal(`Договор ${contract.contractNumber}`, `
      <form id="contract-edit-form" class="form-stack">
        <div class="form-row-2">
          <div class="field"><label>Дата начала</label><input name="startDate" type="date" min="${minDate}" max="${maxDate}" required value="${escapeHtml(contract.startDate)}" /></div>
          <div class="field"><label>Дата окончания</label><input name="endDate" type="date" min="${minDate}" max="${maxDate}" required value="${escapeHtml(contract.endDate)}" /></div>
        </div>
        <div class="field"><label>Арендная плата, ₽</label><input name="monthlyRent" type="number" step="0.01" min="0.01" max="${MAX_MONEY_AMOUNT}" required value="${contract.monthlyRent}" /></div>
        <div class="field"><label>Порядок расчётов</label><input name="paymentTerms" required value="${escapeHtml(contract.paymentTerms)}" /></div>
        <div class="field"><label>Статус</label>
          <select name="status">
            <option value="DRAFT" ${contract.status === 'DRAFT' ? 'selected' : ''}>Черновик</option>
            <option value="ACTIVE" ${contract.status === 'ACTIVE' ? 'selected' : ''}>Действует</option>
            <option value="EXPIRED" ${contract.status === 'EXPIRED' ? 'selected' : ''}>Истёк</option>
            <option value="TERMINATED" ${contract.status === 'TERMINATED' ? 'selected' : ''}>Расторгнут</option>
          </select>
        </div>
        <button type="submit" class="btn btn-primary">Сохранить изменения</button>
      </form>
    `);
    body.querySelector('#contract-edit-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      const startDate = fd.get('startDate');
      const endDate = fd.get('endDate');
      const monthlyRent = Number(fd.get('monthlyRent'));
      const dateErr = this.validateContractDateInputs(startDate, endDate);
      if (dateErr) {
        showToast(dateErr, true);
        return;
      }
      if (!(monthlyRent > 0) || !Number.isFinite(monthlyRent) || monthlyRent > MAX_MONEY_AMOUNT) {
        showToast('Арендная плата должна быть от 0.01 до 1 000 000 000 ₽', true);
        return;
      }
      try {
        await this.api.sendCommand('CONTRACT_UPDATE', {
          id: contract.id,
          version: contract.version,
          startDate,
          endDate,
          monthlyRent,
          paymentTerms: fd.get('paymentTerms'),
          status: fd.get('status')
        });
        showToast('Договор обновлён');
        this.closeAllModals();
        await this.refreshActiveView(false, true);
      } catch (err) {
        showToast(err.message, true);
        this.renderConflictBanner();
      }
    });
  }

  async terminateContract(contract) {
    try {
      await this.api.sendCommand('CONTRACT_TERMINATE', { id: contract.id, version: contract.version });
      showToast(`Договор ${contract.contractNumber} расторгнут`);
      await this.refreshActiveView(false, true);
    } catch (err) {
      showToast(err.message, true);
      this.renderConflictBanner();
    }
  }

  async deleteContract(id) {
    try {
      await this.api.sendCommand('CONTRACT_DELETE', { id });
      showToast('Договор удалён');
      await this.refreshActiveView(false, true);
    } catch (err) {
      showToast(err.message, true);
    }
  }

  async openUploadDocumentModal(existingDoc) {
    this.stopTicketModalPolling();
    try {
      const isTenant = this.state.user?.role === 'TENANT';
      const docTypes = this.state.directories.filter(
        d => d.dirType === 'DOCUMENT_TYPE' && d.active !== false
      );
      const tenants = isTenant || existingDoc ? [] : await this.api.sendCommand('TENANT_LIST', {});
      const contracts = existingDoc ? [] : await this.api.sendCommand('CONTRACT_LIST', {});

      if (!isTenant && !existingDoc && !tenants.length) {
        showToast('Добавьте хотя бы одного арендатора перед загрузкой документа', true);
        return;
      }

      const body = openModal(existingDoc ? `Новая версия: ${existingDoc.title}` : 'Загрузка документа в хранилище', `
        <form id="doc-upload-form" class="form-stack">
          ${existingDoc ? '' : `
            <div class="field"><label>Название документа</label><input name="title" required maxlength="200" placeholder="Договор аренды №..." /></div>
            <div class="field"><label>Тип документа</label>
              <select name="docType">
                ${docTypes.map(d => `<option value="${escapeHtml(d.name)}">${escapeHtml(d.name)}</option>`).join('')}
              </select>
            </div>
            ${isTenant ? '' : `
              <div class="field"><label>Арендатор</label>
                <select name="tenantId" required>
                  ${tenants.map(t => `<option value="${t.id}">${escapeHtml(t.organizationName)}</option>`).join('')}
                </select>
              </div>
            `}
            <div class="field"><label>Договор (необязательно)</label>
              <select name="contractId">
                <option value="">Без привязки к договору</option>
                ${contracts.map(c => `<option value="${c.id}" data-tenant-id="${c.tenantId}">${escapeHtml(c.contractNumber)} — ${escapeHtml(c.tenantName)}</option>`).join('')}
              </select>
            </div>
          `}
          <div class="field"><label>Комментарий к версии</label><input name="comment" maxlength="255" value="${existingDoc ? 'Обновлённая редакция' : 'Первичная редакция'}" /></div>
          <div class="field"><label>Файл документа (до 25 МБ)</label><input name="file" type="file" required /></div>
          <div id="upload-progress-wrap" class="hidden">
            <div class="meta-line" id="upload-progress-text" style="margin-bottom:4px;">Загрузка файла: 0%</div>
            <div class="progress-track"><div id="upload-progress-bar" class="progress-fill"></div></div>
          </div>
          <button type="submit" class="btn btn-primary">Загрузить документ</button>
        </form>
      `);

      if (!existingDoc && !isTenant) {
        const tenantSel = body.querySelector('[name="tenantId"]');
        const contractSel = body.querySelector('[name="contractId"]');
        contractSel.addEventListener('change', () => {
          const opt = contractSel.options[contractSel.selectedIndex];
          if (opt?.dataset?.tenantId) {
            tenantSel.value = opt.dataset.tenantId;
          }
        });
      }

      body.querySelector('#doc-upload-form').addEventListener('submit', async (e) => {
        e.preventDefault();
        const fd = new FormData(e.target);
        const file = fd.get('file');
        if (!file || file.size === 0) {
          showToast('Выберите непустой файл', true);
          return;
        }
        if (file.size > this.api.maxUploadBytes) {
          showToast('Файл превышает максимально допустимый размер (25 МБ)', true);
          return;
        }

        const wrap = body.querySelector('#upload-progress-wrap');
        const bar = body.querySelector('#upload-progress-bar');
        const txt = body.querySelector('#upload-progress-text');
        wrap.classList.remove('hidden');

        try {
          await this.api.uploadFileInChunks(file, {
            docType: existingDoc ? existingDoc.docType : fd.get('docType'),
            title: existingDoc ? existingDoc.title : fd.get('title'),
            tenantId: existingDoc ? existingDoc.tenantId : (isTenant ? this.state.user.tenantId : Number(fd.get('tenantId'))),
            contractId: existingDoc ? existingDoc.contractId : (fd.get('contractId') ? Number(fd.get('contractId')) : null),
            existingDocumentId: existingDoc ? existingDoc.id : null,
            comment: fd.get('comment')
          }, (pct) => {
            bar.style.width = `${pct}%`;
            txt.textContent = `Загрузка файла: ${pct}%`;
          });
          showToast(existingDoc ? 'Новая версия документа загружена' : 'Документ сохранён в хранилище');
          this.closeAllModals();
          await this.refreshActiveView(false, true);
        } catch (err) {
          showToast(err.message, true);
          this.renderConflictBanner();
        }
      });
    } catch (err) {
      showToast(err.message, true);
    }
  }

  async openEditDocumentMetaModal(doc) {
    this.stopTicketModalPolling();
    try {
      const docTypes = this.state.directories.filter(
        d => d.dirType === 'DOCUMENT_TYPE' && (d.active !== false || d.name === doc.docType)
      );
      const contracts = await this.api.sendCommand('CONTRACT_LIST', { tenantId: doc.tenantId });
      const tenantContracts = (contracts || []).filter(c => Number(c.tenantId) === Number(doc.tenantId));

      const body = openModal(`Редактирование документа: ${doc.title}`, `
        <form id="doc-meta-form" class="form-stack">
          <div class="field"><label>Название документа</label><input name="title" required maxlength="200" value="${escapeHtml(doc.title)}" /></div>
          <div class="field"><label>Тип документа</label>
            <select name="docType">
              ${docTypes.map(d => `<option value="${escapeHtml(d.name)}" ${doc.docType === d.name ? 'selected' : ''}>${escapeHtml(d.name)}</option>`).join('')}
            </select>
          </div>
          <div class="field"><label>Привязанный договор</label>
            <select name="contractId">
              <option value="">Без привязки к договору</option>
              ${tenantContracts.map(c => `<option value="${c.id}" ${Number(doc.contractId) === Number(c.id) ? 'selected' : ''}>${escapeHtml(c.contractNumber)}</option>`).join('')}
            </select>
          </div>
          <button type="submit" class="btn btn-primary">Сохранить изменения</button>
        </form>
      `);
      body.querySelector('#doc-meta-form').addEventListener('submit', async (e) => {
        e.preventDefault();
        const fd = new FormData(e.target);
        try {
          await this.api.sendCommand('DOCUMENT_UPDATE_META', {
            id: doc.id,
            version: doc.version,
            title: fd.get('title'),
            docType: fd.get('docType'),
            contractId: fd.get('contractId') ? Number(fd.get('contractId')) : null
          });
          showToast('Метаданные документа обновлены');
          this.closeAllModals();
          await this.refreshActiveView(false, true);
        } catch (err) {
          showToast(err.message, true);
          this.renderConflictBanner();
        }
      });
    } catch (err) {
      showToast(err.message, true);
    }
  }

  async deleteDocument(id) {
    try {
      await this.api.sendCommand('DOCUMENT_DELETE', { id });
      showToast('Документ удалён');
      await this.refreshActiveView(false, true);
    } catch (err) {
      showToast(err.message, true);
    }
  }

  async previewDocument(docId, versionNumber = null) {
    this.stopTicketModalPolling();
    try {
      const { blob, fileName, mimeType } = await this.api.fetchDocumentBlob(docId, versionNumber);
      if (this.activePreviewObjectUrl) {
        URL.revokeObjectURL(this.activePreviewObjectUrl);
      }
      const lower = (fileName || '').toLowerCase();
      const url = URL.createObjectURL(blob);
      this.activePreviewObjectUrl = url;

      let viewerHtml = '';
      if (mimeType.startsWith('image/') || /\.(png|jpe?g|gif|webp|svg)$/.test(lower)) {
        viewerHtml = `<img class="preview-image" src="${url}" alt="${escapeHtml(fileName)}" />`;
      } else if (mimeType === 'application/pdf' || lower.endsWith('.pdf')) {
        viewerHtml = `<iframe class="preview-frame" src="${url}" title="${escapeHtml(fileName)}"></iframe>`;
      } else if (mimeType.startsWith('text/') || mimeType === 'application/json' || /\.(txt|csv|json|xml|log)$/.test(lower)) {
        const text = await blob.text();
        viewerHtml = `<pre class="preview-text">${escapeHtml(text)}</pre>`;
      } else {
        viewerHtml = `<div class="empty-state">Предпросмотр недоступен для данного формата файла. Скачайте документ на устройство.</div>`;
      }

      const body = openModal(`Предпросмотр: ${fileName}`, `
        <div class="form-stack">
          ${viewerHtml}
          <div style="display:flex; justify-content:flex-end; gap:10px;">
            <button type="button" id="preview-download-btn" class="btn btn-primary btn-sm">Скачать файл</button>
          </div>
        </div>
      `, { wide: true });

      body.querySelector('#preview-download-btn').addEventListener('click', () => {
        const link = document.createElement('a');
        link.href = url;
        link.download = fileName;
        document.body.appendChild(link);
        link.click();
        link.remove();
      });
    } catch (err) {
      showToast(err.message, true);
    }
  }

  async downloadDocument(docId, versionNumber = null) {
    try {
      await this.api.downloadFileInChunks(docId, versionNumber);
      showToast('Файл скачан');
    } catch (err) {
      showToast(err.message, true);
    }
  }

  async openVersionsModal(docId) {
    this.stopTicketModalPolling();
    try {
      const versions = await this.api.sendCommand('DOCUMENT_VERSIONS', { documentId: docId });
      const body = openModal('История версий документа', `
        <div class="table-wrap">
          <table>
            <thead><tr><th>Версия</th><th>Файл и SHA-256</th><th>Размер</th><th>Автор</th><th>Дата</th><th></th></tr></thead>
            <tbody>
              ${versions.map(v => `
                <tr>
                  <td class="mono">v${v.versionNumber}</td>
                  <td>
                    ${escapeHtml(v.fileName)}
                    <div class="meta-line">${escapeHtml(v.comment || '')}</div>
                    ${v.sha256Hash ? `<div class="meta-line mono" title="${escapeHtml(v.sha256Hash)}">SHA-256: ${escapeHtml(v.sha256Hash.slice(0, 16))}…</div>` : ''}
                  </td>
                  <td class="mono">${formatBytes(v.fileSize)}</td>
                  <td>${escapeHtml(v.authorName)}</td>
                  <td class="mono">${formatDate(v.uploadedAt)}</td>
                  <td>
                    <div style="display:flex; gap:6px;">
                      <button class="btn btn-outline btn-sm" data-ver-preview="${v.versionNumber}">Просмотр</button>
                      <button class="btn btn-outline btn-sm" data-ver-dl="${v.versionNumber}">Скачать</button>
                    </div>
                  </td>
                </tr>
              `).join('')}
            </tbody>
          </table>
        </div>
      `, { wide: true });
      body.querySelectorAll('[data-ver-preview]').forEach(btn => {
        btn.addEventListener('click', () => this.previewDocument(docId, Number(btn.dataset.verPreview)));
      });
      body.querySelectorAll('[data-ver-dl]').forEach(btn => {
        btn.addEventListener('click', () => this.downloadDocument(docId, Number(btn.dataset.verDl)));
      });
    } catch (err) {
      showToast(err.message, true);
    }
  }

  async openCreateChargeModal() {
    this.stopTicketModalPolling();
    try {
      const contracts = await this.api.sendCommand('CONTRACT_LIST', { status: 'ACTIVE' });
      if (!contracts.length) {
        showToast('Нет действующих договоров для формирования начисления', true);
        return;
      }
      const defaultAmount = contracts[0].monthlyRent;
      const periodDef = currentMonthIso();
      const dueDef = addDaysIso(10);
      const body = openModal('Новое арендное начисление', `
        <form id="charge-form" class="form-stack">
          <div class="field"><label>Договор аренды</label>
            <select name="contractId" required>
              ${contracts.map(c => `<option value="${c.id}" data-rent="${c.monthlyRent}">${escapeHtml(c.contractNumber)} — ${escapeHtml(c.tenantName)} (${c.monthlyRent} ₽)</option>`).join('')}
            </select>
          </div>
          <div class="form-row-2">
            <div class="field"><label>Период (ГГГГ-ММ)</label><input name="period" required pattern="\\d{4}-(0[1-9]|1[0-2])" value="${periodDef}" /></div>
            <div class="field"><label>Срок оплаты</label><input name="dueDate" type="date" required value="${dueDef}" /></div>
          </div>
          <div class="field"><label>Сумма начисления, ₽</label><input name="chargeAmount" type="number" step="0.01" min="0.01" max="${MAX_MONEY_AMOUNT}" required value="${defaultAmount}" /></div>
          <div class="field"><label>Примечание</label><input name="notes" placeholder="Ежемесячная арендная плата" /></div>
          <button type="submit" class="btn btn-primary">Сформировать начисление</button>
        </form>
      `);
      const contractSel = body.querySelector('[name="contractId"]');
      const amountInput = body.querySelector('[name="chargeAmount"]');
      contractSel.addEventListener('change', () => {
        const selected = contractSel.options[contractSel.selectedIndex];
        if (selected?.dataset?.rent) {
          amountInput.value = selected.dataset.rent;
        }
      });
      body.querySelector('#charge-form').addEventListener('submit', async (e) => {
        e.preventDefault();
        const fd = new FormData(e.target);
        const period = String(fd.get('period') || '').trim();
        const chargeAmount = Number(fd.get('chargeAmount'));
        if (!/^\d{4}-(0[1-9]|1[0-2])$/.test(period)) {
          showToast('Период должен быть указан в формате ГГГГ-ММ', true);
          return;
        }
        if (!(chargeAmount > 0) || chargeAmount > MAX_MONEY_AMOUNT) {
          showToast('Сумма начисления должна быть от 0.01 до 1 000 000 000 ₽', true);
          return;
        }
        try {
          await this.api.sendCommand('CHARGE_CREATE', {
            contractId: Number(fd.get('contractId')),
            period,
            dueDate: fd.get('dueDate'),
            chargeAmount,
            notes: fd.get('notes')
          });
          showToast('Начисление создано');
          this.closeAllModals();
          await this.refreshActiveView(false, true);
        } catch (err) {
          showToast(err.message, true);
        }
      });
    } catch (err) {
      showToast(err.message, true);
    }
  }

  openBatchChargeModal() {
    this.stopTicketModalPolling();
    const periodDef = currentMonthIso();
    const dueDef = addDaysIso(10);
    const body = openModal('Пакетное формирование начислений за месяц', `
      <form id="batch-charge-form" class="form-stack">
        <div class="meta-line">Счета будут автоматически выставлены по всем действующим договорам аренды (уже выставленные за этот период будут пропущены).</div>
        <div class="form-row-2">
          <div class="field"><label>Период (ГГГГ-ММ)</label><input name="period" required pattern="\\d{4}-(0[1-9]|1[0-2])" value="${periodDef}" /></div>
          <div class="field"><label>Срок оплаты</label><input name="dueDate" type="date" required value="${dueDef}" /></div>
        </div>
        <div class="field"><label>Примечание</label><input name="notes" value="Ежемесячная арендная плата" /></div>
        <button type="submit" class="btn btn-primary">Сформировать счета</button>
      </form>
    `);
    body.querySelector('#batch-charge-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      const period = String(fd.get('period') || '').trim();
      if (!/^\d{4}-(0[1-9]|1[0-2])$/.test(period)) {
        showToast('Период должен быть указан в формате ГГГГ-ММ', true);
        return;
      }
      try {
        const res = await this.api.sendCommand('CHARGE_GENERATE_BATCH', {
          period,
          dueDate: fd.get('dueDate'),
          notes: fd.get('notes')
        });
        showToast(`Создано начислений: ${res.createdCount} (пропущено: ${res.skippedCount})`);
        this.closeAllModals();
        await this.refreshActiveView(false, true);
      } catch (err) {
        showToast(err.message, true);
      }
    });
  }

  async openPaymentHistoryModal(chargeId) {
    this.stopTicketModalPolling();
    try {
      const res = await this.api.sendCommand('PAYMENT_HISTORY', { chargeId });
      const cp = res.charge;
      const txs = res.transactions || [];
      openModal(`История платежей по счёту ${cp.period}`, `
        <div class="form-stack">
          <div class="meta-line">
            Договор: <strong class="mono">${escapeHtml(cp.contractNumber)}</strong> · ${escapeHtml(cp.tenantName)}<br/>
            Начислено: <strong>${formatMoney(cp.chargeAmount)}</strong> · Оплачено: <strong>${formatMoney(cp.paidAmount)}</strong> · Остаток: <strong>${formatMoney(cp.debtAmount)}</strong>
          </div>
          ${txs.length === 0
            ? '<div class="empty-state">По данному начислению платежи ещё не поступали.</div>'
            : `<div class="table-wrap"><table>
                <thead><tr><th>Дата оплаты</th><th class="num-col">Сумма</th><th>Примечание</th><th>Принял</th></tr></thead>
                <tbody>
                  ${txs.map(tx => `<tr>
                    <td class="mono">${escapeHtml(tx.paidDate)}</td>
                    <td class="num-col"><strong>${formatMoney(tx.amount)}</strong></td>
                    <td>${escapeHtml(tx.notes || '—')}</td>
                    <td>${escapeHtml(tx.recordedByName)}</td>
                  </tr>`).join('')}
                </tbody>
              </table></div>`}
        </div>
      `, { wide: true });
    } catch (err) {
      showToast(err.message, true);
    }
  }

  async openInvoiceModal(chargeId) {
    this.stopTicketModalPolling();
    try {
      const inv = await this.api.sendCommand('CHARGE_INVOICE', { chargeId });
      const cp = inv.charge;
      const tenant = inv.tenant || {};
      const contract = inv.contract || {};
      const st = statusLabel(cp.status);

      const body = openModal(`Счёт на оплату ${inv.invoiceNumber}`, `
        <div class="form-stack">
          <div class="invoice-sheet">
            <div class="invoice-header">
              <div>
                <div style="font-size:18px; font-weight:700;">Счёт на оплату ${escapeHtml(inv.invoiceNumber)}</div>
                <div class="meta-line">Период начисления: <strong class="mono">${escapeHtml(cp.period)}</strong> · Срок оплаты: <strong class="mono">${escapeHtml(cp.dueDate)}</strong></div>
              </div>
              <span class="status-text ${st.cls}">${st.text}</span>
            </div>

            <div class="form-row-2" style="margin-bottom:16px;">
              <div>
                <div class="meta-line">Арендодатель</div>
                <div><strong>Администрация ТРЦ «Атриум»</strong></div>
                <div class="meta-line">Управление коммерческой недвижимостью</div>
              </div>
              <div>
                <div class="meta-line">Плательщик (Арендатор)</div>
                <div><strong>${escapeHtml(tenant.organizationName || cp.tenantName)}</strong></div>
                <div class="meta-line">ИНН: <span class="mono">${escapeHtml(tenant.inn || '—')}</span>${tenant.kpp ? ` · КПП: <span class="mono">${escapeHtml(tenant.kpp)}</span>` : ''}</div>
              </div>
            </div>

            <div class="table-wrap" style="margin-bottom:14px;">
              <table>
                <thead>
                  <tr><th>Назначение платежа</th><th class="num-col">Начислено</th><th class="num-col">Оплачено</th><th class="num-col">К доплате</th></tr>
                </thead>
                <tbody>
                  <tr>
                    <td>Арендная плата за ${escapeHtml(cp.period)} по договору <span class="mono">${escapeHtml(cp.contractNumber)}</span> (помещение №${escapeHtml(contract.premiseNumber || '—')})</td>
                    <td class="num-col">${formatMoney(cp.chargeAmount)}</td>
                    <td class="num-col">${formatMoney(cp.paidAmount)}</td>
                    <td class="num-col"><strong>${formatMoney(cp.debtAmount)}</strong></td>
                  </tr>
                </tbody>
              </table>
            </div>
            <div class="meta-line">Условия оплаты: ${escapeHtml(contract.paymentTerms || 'Согласно договору аренды')}</div>
          </div>

          <div class="no-print" style="display:flex; justify-content:flex-end; gap:10px;">
            <button type="button" id="print-invoice-btn" class="btn btn-primary btn-sm">Распечатать / Сохранить PDF</button>
          </div>
        </div>
      `, { wide: true });

      body.querySelector('#print-invoice-btn').addEventListener('click', () => window.print());
    } catch (err) {
      showToast(err.message, true);
    }
  }

  openPaymentModal(cp) {
    this.stopTicketModalPolling();
    const debt = Number(cp.debtAmount || 0);
    const body = openModal(`Оплата по счёту ${cp.period}`, `
      <form id="payment-form" class="form-stack">
        <div class="meta-line">Арендатор: <strong>${escapeHtml(cp.tenantName)}</strong> · Начислено: <strong>${formatMoney(cp.chargeAmount)}</strong> · Остаток к оплате: <strong>${formatMoney(debt)}</strong></div>
        <div class="form-row-2">
          <div class="field"><label>Сумма платежа, ₽</label><input id="payment-amount-input" name="paymentAmount" type="number" step="0.01" min="0.01" required value="${debt}" /></div>
          <div class="field"><label>Дата оплаты</label><input name="paidDate" type="date" required value="${todayIso()}" /></div>
        </div>
        <div id="payment-hint" class="meta-line"></div>
        <div class="field"><label>Комментарий</label><input name="notes" placeholder="Платёжное поручение №..." /></div>
        <button type="submit" class="btn btn-primary">Зафиксировать платёж</button>
      </form>
    `);

    const amountInput = body.querySelector('#payment-amount-input');
    const hintBox = body.querySelector('#payment-hint');

    const updateHint = () => {
      const val = Number(amountInput.value);
      if (!Number.isFinite(val) || val <= 0) {
        hintBox.className = 'meta-line status-danger';
        hintBox.textContent = 'Введите сумму платежа больше нуля.';
        return;
      }
      if (val > debt + 0.009) {
        const overpay = Math.round((val - debt) * 100) / 100;
        hintBox.className = 'meta-line status-danger';
        hintBox.textContent = `Переплата сверх начисленной суммы: ${formatMoney(overpay)} (максимально к оплате: ${formatMoney(debt)}).`;
      } else if (val < debt - 0.009) {
        const shortfall = Math.round((debt - val) * 100) / 100;
        hintBox.className = 'meta-line status-warn';
        hintBox.textContent = `Нехватка средств для полного закрытия счёта: ${formatMoney(shortfall)} (счёт будет оплачен частично).`;
      } else {
        hintBox.className = 'meta-line status-ok';
        hintBox.textContent = 'Сумма соответствует остатку задолженности — счёт будет полностью погашен.';
      }
    };

    amountInput.addEventListener('input', updateHint);
    updateHint();

    body.querySelector('#payment-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      const paymentAmount = Number(fd.get('paymentAmount'));
      if (!(paymentAmount > 0) || paymentAmount > MAX_MONEY_AMOUNT) {
        showToast('Сумма платежа должна быть от 0.01 до 1 000 000 000 ₽', true);
        return;
      }
      if (paymentAmount > debt + 0.009) {
        const overpay = Math.round((paymentAmount - debt) * 100) / 100;
        showToast(`Переплата на ${formatMoney(overpay)}: сумма оплаты превышает остаток к оплате (${formatMoney(debt)})`, true);
        return;
      }
      try {
        const updated = await this.api.sendCommand('PAYMENT_RECORD', {
          id: cp.id,
          version: cp.version,
          paymentAmount,
          paidDate: fd.get('paidDate'),
          notes: fd.get('notes')
        });
        if (Number(updated?.debtAmount || 0) > 0.009) {
          showToast(`Платёж учтён. Нехватка средств до полного погашения: ${formatMoney(updated.debtAmount)}`);
        } else {
          showToast('Платёж учтён, счёт полностью оплачен');
        }
        this.closeAllModals();
        await this.refreshActiveView(false, true);
      } catch (err) {
        showToast(err.message, true);
        this.renderConflictBanner();
      }
    });
  }

  async openCreateTicketModal() {
    this.stopTicketModalPolling();
    try {
      const isTenant = this.state.user?.role === 'TENANT';
      const tenants = isTenant ? [] : await this.api.sendCommand('TENANT_LIST', {});
      if (!isTenant && !tenants.length) {
        showToast('Нет арендаторов для создания обращения', true);
        return;
      }
      const body = openModal('Новое обращение в администрацию ТРЦ', `
        <form id="ticket-form" class="form-stack">
          ${isTenant ? '' : `
            <div class="field"><label>Арендатор</label>
              <select name="tenantId" required>
                ${tenants.map(t => `<option value="${t.id}">${escapeHtml(t.organizationName)}</option>`).join('')}
              </select>
            </div>
          `}
          <div class="field"><label>Тема</label><input name="subject" required maxlength="200" placeholder="Краткая суть обращения" /></div>
          <div class="field"><label>Приоритет</label>
            <select name="priority">
              <option value="LOW">Низкий</option>
              <option value="MEDIUM" selected>Средний</option>
              <option value="HIGH">Высокий</option>
              <option value="URGENT">Срочный</option>
            </select>
          </div>
          <div class="field"><label>Подробное описание</label><textarea name="description" rows="4" required></textarea></div>
          <button type="submit" class="btn btn-primary">Отправить обращение</button>
        </form>
      `);
      body.querySelector('#ticket-form').addEventListener('submit', async (e) => {
        e.preventDefault();
        const fd = new FormData(e.target);
        try {
          await this.api.sendCommand('TICKET_CREATE', {
            tenantId: isTenant ? this.state.user.tenantId : Number(fd.get('tenantId')),
            subject: fd.get('subject'),
            priority: fd.get('priority'),
            description: fd.get('description')
          });
          showToast('Обращение зарегистрировано');
          this.closeAllModals();
          await this.refreshActiveView(false, true);
        } catch (err) {
          showToast(err.message, true);
        }
      });
    } catch (err) {
      showToast(err.message, true);
    }
  }

  renderTicketCommentsHtml(comments) {
    if (!comments || comments.length === 0) {
      return '<div class="meta-line">Сообщений пока нет.</div>';
    }
    const role = this.state.user?.role;
    const userId = this.state.user?.id;
    return comments.map(c => {
      const canDelete = role !== 'TENANT' || Number(c.authorUserId) === Number(userId);
      return `
        <div style="border:1px solid var(--border-hairline); border-radius:8px; padding:10px;">
          <div style="display:flex; justify-content:space-between; align-items:center; gap:8px;">
            <div class="meta-line"><strong>${escapeHtml(c.authorName)}</strong> · ${escapeHtml(roleTitle(c.authorRole))}</div>
            ${canDelete ? `<button type="button" class="btn btn-outline btn-sm" data-delete-comment="${c.id}">Удалить</button>` : ''}
          </div>
          <div style="margin-top:4px;">${escapeHtml(c.message)}</div>
        </div>
      `;
    }).join('');
  }

  updateOpenTicketThreadDom(tk) {
    const metaEl = document.getElementById('ticket-modal-meta');
    const listEl = document.getElementById('ticket-comments-list');
    if (metaEl) {
      metaEl.textContent = `${tk.tenantName} · Статус: ${statusLabel(tk.status).text}`;
    }
    if (listEl) {
      listEl.innerHTML = this.renderTicketCommentsHtml(tk.comments || []);
      listEl.scrollTop = listEl.scrollHeight;
    }
  }

  openTicketThreadModal(tk) {
    this.activeTicketModalId = tk.id;
    this.activeTicketCommentCount = (tk.comments || []).length;
    this.activeTicketStatus = tk.status;

    const body = openModal(`Обращение #${tk.id}: ${tk.subject}`, `
      <div class="form-stack">
        <div id="ticket-modal-meta" class="meta-line">${escapeHtml(tk.tenantName)} · Статус: ${statusLabel(tk.status).text}</div>
        <p style="margin:0; padding:12px; background:var(--bg-subtle); border-radius:8px;">${escapeHtml(tk.description)}</p>
        <div id="ticket-comments-list" style="display:flex; flex-direction:column; gap:8px; max-height:240px; overflow-y:auto;">
          ${this.renderTicketCommentsHtml(tk.comments || [])}
        </div>
        <form id="comment-form" class="form-stack">
          <div class="field"><label>Новый комментарий</label><textarea name="message" rows="2" required></textarea></div>
          <button type="submit" class="btn btn-primary btn-sm">Отправить комментарий</button>
        </form>
      </div>
    `);

    const listEl = body.querySelector('#ticket-comments-list');
    listEl.scrollTop = listEl.scrollHeight;

    listEl.addEventListener('click', async (e) => {
      const delBtn = e.target.closest('[data-delete-comment]');
      if (!delBtn) return;
      const commentId = Number(delBtn.dataset.deleteComment);
      try {
        await this.api.sendCommand('TICKET_COMMENT_DELETE', { commentId });
        showToast('Сообщение удалено');
        await this.refreshActiveView(false, true);
        const updatedTk = this.state.tickets.find(x => x.id === tk.id);
        if (updatedTk) {
          this.activeTicketCommentCount = (updatedTk.comments || []).length;
          this.activeTicketStatus = updatedTk.status;
          this.updateOpenTicketThreadDom(updatedTk);
        }
      } catch (err) {
        showToast(err.message, true);
      }
    });

    body.querySelector('#comment-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const formEl = e.target;
      const textarea = formEl.querySelector('textarea[name="message"]');
      const message = textarea.value.trim();
      if (!message) return;
      try {
        await this.api.sendCommand('TICKET_COMMENT_ADD', { ticketId: tk.id, message });
        textarea.value = '';
        showToast('Комментарий добавлен');
        await this.refreshActiveView(false, true);
        const updatedTk = this.state.tickets.find(x => x.id === tk.id);
        if (updatedTk) {
          this.activeTicketCommentCount = (updatedTk.comments || []).length;
          this.activeTicketStatus = updatedTk.status;
          this.updateOpenTicketThreadDom(updatedTk);
        }
      } catch (err) {
        showToast(err.message, true);
      }
    });

    this.startTicketModalPolling();
  }

  openTicketStatusModal(tk) {
    this.stopTicketModalPolling();
    const body = openModal(`Статус обращения #${tk.id}`, `
      <form id="ticket-status-form" class="form-stack">
        <div class="field"><label>Статус</label>
          <select name="status">
            <option value="OPEN" ${tk.status === 'OPEN' ? 'selected' : ''}>Открыто</option>
            <option value="IN_PROGRESS" ${tk.status === 'IN_PROGRESS' ? 'selected' : ''}>В работе</option>
            <option value="RESOLVED" ${tk.status === 'RESOLVED' ? 'selected' : ''}>Решено</option>
            <option value="CLOSED" ${tk.status === 'CLOSED' ? 'selected' : ''}>Закрыто</option>
          </select>
        </div>
        <div class="field"><label>Приоритет</label>
          <select name="priority">
            <option value="LOW" ${tk.priority === 'LOW' ? 'selected' : ''}>Низкий</option>
            <option value="MEDIUM" ${tk.priority === 'MEDIUM' ? 'selected' : ''}>Средний</option>
            <option value="HIGH" ${tk.priority === 'HIGH' ? 'selected' : ''}>Высокий</option>
            <option value="URGENT" ${tk.priority === 'URGENT' ? 'selected' : ''}>Срочный</option>
          </select>
        </div>
        <button type="submit" class="btn btn-primary">Сохранить</button>
      </form>
    `);
    body.querySelector('#ticket-status-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      try {
        await this.api.sendCommand('TICKET_UPDATE', {
          id: tk.id,
          version: tk.version,
          status: fd.get('status'),
          priority: fd.get('priority')
        });
        showToast('Статус обращения обновлён');
        this.closeAllModals();
        await this.refreshActiveView(false, true);
      } catch (err) {
        showToast(err.message, true);
        this.renderConflictBanner();
      }
    });
  }

  async deleteTicket(id) {
    try {
      await this.api.sendCommand('TICKET_DELETE', { id });
      showToast('Обращение удалено');
      await this.refreshActiveView(false, true);
    } catch (err) {
      showToast(err.message, true);
    }
  }

  async previewReport(reportType) {
    try {
      this.state.reportPreview = await this.api.sendCommand('REPORT_PREVIEW', { reportType });
      document.getElementById('main-content').innerHTML = renderWorkspaceView(this.state);
      this.state.lastRenderSignature = this.buildViewSignature('reports');
    } catch (err) {
      showToast(err.message, true);
    }
  }

  async exportCsv(reportType) {
    try {
      const res = await this.api.sendCommand('REPORT_CSV', { reportType });
      triggerTextDownload(res.fileName, res.csvContent);
      showToast(`Отчёт ${res.fileName} сформирован`);
    } catch (err) {
      showToast(err.message, true);
    }
  }

  async exportAuditCsv() {
    try {
      const res = await this.api.sendCommand('AUDIT_EXPORT_CSV', {
        userLogin: this.state.filters.auditUser,
        action: this.state.filters.auditAction,
        dateFrom: this.state.filters.auditDateFrom || null,
        dateTo: this.state.filters.auditDateTo || null
      });
      triggerTextDownload(res.fileName, res.csvContent);
      showToast(`Журнал ${res.fileName} экспортирован`);
    } catch (err) {
      showToast(err.message, true);
    }
  }

  async openUserModal(user) {
    this.stopTicketModalPolling();
    const isEdit = Boolean(user);
    const isSelf = isEdit && user.id === this.state.user?.id;
    try {
      const tenants = await this.api.sendCommand('TENANT_LIST', {});
      const currentRole = user?.role || 'STAFF';
      const body = openModal(isEdit ? `Редактирование: ${user.login}` : 'Создание учётной записи', `
        <form id="user-form" class="form-stack">
          <div class="form-row-2">
            <div class="field"><label>Логин</label><input name="login" ${isEdit ? 'disabled' : 'required'} pattern="[A-Za-z0-9_.-]{3,64}" value="${escapeHtml(user?.login || '')}" /></div>
            <div class="field"><label>${isEdit ? 'Новый пароль (необязательно)' : 'Пароль (от 6 символов)'}</label><input name="password" type="password" ${isEdit ? '' : 'required'} minlength="6" placeholder="${isEdit ? 'Без изменений' : ''}" /></div>
          </div>
          <div class="field"><label>ФИО</label><input name="fullName" required value="${escapeHtml(user?.fullName || '')}" /></div>
          <div class="form-row-2">
            <div class="field"><label>Роль</label>
              <select name="role" ${isSelf ? 'disabled' : ''}>
                <option value="STAFF" ${currentRole === 'STAFF' ? 'selected' : ''}>Сотрудник ТРЦ</option>
                <option value="TENANT" ${currentRole === 'TENANT' ? 'selected' : ''}>Арендатор</option>
                <option value="ADMIN" ${currentRole === 'ADMIN' ? 'selected' : ''}>Администратор</option>
              </select>
            </div>
            <div class="field"><label>Привязка к арендатору</label>
              <select name="tenantId" ${currentRole !== 'TENANT' ? 'disabled' : ''}>
                <option value="">Не привязан</option>
                ${tenants.map(t => `<option value="${t.id}" ${Number(user?.tenantId) === Number(t.id) ? 'selected' : ''}>${escapeHtml(t.organizationName)}</option>`).join('')}
              </select>
            </div>
          </div>
          <button type="submit" class="btn btn-primary">${isEdit ? 'Сохранить изменения' : 'Создать учётную запись'}</button>
        </form>
      `);
      const roleSelect = body.querySelector('[name="role"]');
      const tenantSelect = body.querySelector('[name="tenantId"]');
      roleSelect.addEventListener('change', () => {
        const isTenantRole = roleSelect.value === 'TENANT';
        tenantSelect.disabled = !isTenantRole;
        if (!isTenantRole) tenantSelect.value = '';
      });

      body.querySelector('#user-form').addEventListener('submit', async (e) => {
        e.preventDefault();
        const fd = new FormData(e.target);
        const role = isSelf ? user.role : fd.get('role');
        const tenantIdVal = role === 'TENANT' ? tenantSelect.value : '';
        const newPass = String(fd.get('password') || '').trim();
        if (!isEdit) {
          const login = String(fd.get('login') || '').trim();
          if (!/^[A-Za-z0-9_.-]{3,64}$/.test(login)) {
            showToast('Логин должен содержать 3–64 символа (латиница, цифры, _, ., -)', true);
            return;
          }
        }
        if ((!isEdit || newPass) && newPass.length < 6) {
          showToast('Пароль должен содержать не менее 6 символов', true);
          return;
        }
        if (role === 'TENANT' && !tenantIdVal) {
          showToast('Для роли «Арендатор» выберите организацию', true);
          return;
        }
        try {
          if (isEdit) {
            const payload = {
              id: user.id,
              version: user.version,
              fullName: fd.get('fullName'),
              role,
              tenantId: role === 'TENANT' && tenantIdVal ? Number(tenantIdVal) : null
            };
            if (newPass) payload.password = newPass;
            await this.api.sendCommand('USER_UPDATE', payload);
            showToast('Пользователь обновлён');
          } else {
            await this.api.sendCommand('USER_CREATE', {
              login: fd.get('login'),
              password: newPass,
              fullName: fd.get('fullName'),
              role,
              tenantId: role === 'TENANT' && tenantIdVal ? Number(tenantIdVal) : null
            });
            showToast('Пользователь создан');
          }
          this.closeAllModals();
          await this.refreshActiveView(false, true);
        } catch (err) {
          showToast(err.message, true);
          this.renderConflictBanner();
        }
      });
    } catch (err) {
      showToast(err.message, true);
    }
  }

  async toggleBlockUser(user) {
    try {
      await this.api.sendCommand('USER_UPDATE', {
        id: user.id,
        version: user.version,
        blocked: !user.blocked
      });
      showToast(user.blocked ? 'Пользователь разблокирован' : 'Пользователь заблокирован');
      await this.refreshActiveView(false, true);
    } catch (err) {
      showToast(err.message, true);
      this.renderConflictBanner();
    }
  }

  async deleteUser(id) {
    try {
      await this.api.sendCommand('USER_DELETE', { id });
      showToast('Пользователь удалён');
      await this.refreshActiveView(false, true);
    } catch (err) {
      showToast(err.message, true);
    }
  }

  openDirectoryModal(item) {
    this.stopTicketModalPolling();
    const isEdit = Boolean(item);
    const body = openModal(isEdit ? 'Редактирование записи справочника' : 'Новая запись справочника', `
      <form id="dir-form" class="form-stack">
        <div class="field"><label>Тип справочника</label>
          <select name="dirType" ${isEdit ? 'disabled' : ''}>
            <option value="DOCUMENT_TYPE" ${item?.dirType === 'DOCUMENT_TYPE' ? 'selected' : ''}>Тип документа</option>
            <option value="PREMISE_PURPOSE" ${item?.dirType === 'PREMISE_PURPOSE' ? 'selected' : ''}>Назначение помещения</option>
            <option value="BUSINESS_CATEGORY" ${item?.dirType === 'BUSINESS_CATEGORY' ? 'selected' : ''}>Категория арендатора</option>
          </select>
        </div>
        <div class="form-row-2">
          <div class="field"><label>Код</label><input name="code" ${isEdit ? 'disabled' : 'required'} placeholder="CUSTOM_CODE" value="${escapeHtml(item?.code || '')}" /></div>
          <div class="field"><label>Наименование</label><input name="name" required value="${escapeHtml(item?.name || '')}" /></div>
        </div>
        <div class="field"><label>Описание</label><input name="description" value="${escapeHtml(item?.description || '')}" /></div>
        ${isEdit ? `
          <label style="display:flex; align-items:center; gap:8px; font-size:13px;">
            <input name="active" type="checkbox" ${item.active ? 'checked' : ''} />
            Запись активна (доступна в списках)
          </label>
        ` : ''}
        <button type="submit" class="btn btn-primary">${isEdit ? 'Сохранить' : 'Добавить'}</button>
      </form>
    `);
    body.querySelector('#dir-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      try {
        if (isEdit) {
          await this.api.sendCommand('DIRECTORY_UPDATE', {
            id: item.id,
            version: item.version,
            name: fd.get('name'),
            description: fd.get('description'),
            active: body.querySelector('[name="active"]').checked
          });
          showToast('Запись справочника обновлена');
        } else {
          const code = String(fd.get('code') || '').trim().toUpperCase();
          if (!/^[A-Z0-9_]{2,64}$/.test(code)) {
            showToast('Код должен содержать 2–64 символа (латинские буквы, цифры и _)', true);
            return;
          }
          await this.api.sendCommand('DIRECTORY_CREATE', { ...Object.fromEntries(fd.entries()), code });
          showToast('Запись добавлена');
        }
        this.closeAllModals();
        await this.refreshActiveView(false, true);
      } catch (err) {
        showToast(err.message, true);
        this.renderConflictBanner();
      }
    });
  }

  async deleteDirectory(id) {
    try {
      await this.api.sendCommand('DIRECTORY_DELETE', { id });
      showToast('Запись справочника удалена');
      await this.refreshActiveView(false, true);
    } catch (err) {
      showToast(err.message, true);
    }
  }

  async createBackup() {
    try {
      const res = await this.api.sendCommand('BACKUP_CREATE');
      triggerTextDownload(res.fileName, res.backupJson, 'application/json;charset=utf-8');
      showToast('Резервная копия создана и скачана');
      await this.refreshActiveView(false, true);
    } catch (err) {
      showToast(err.message, true);
    }
  }

  async downloadServerBackup(fileName) {
    try {
      const res = await this.api.sendCommand('BACKUP_DOWNLOAD', { fileName });
      triggerTextDownload(res.fileName, res.backupJson, 'application/json;charset=utf-8');
      showToast(`Копия ${res.fileName} скачана`);
    } catch (err) {
      showToast(err.message, true);
    }
  }

  async restoreServerBackup(fileName) {
    try {
      await this.api.sendCommand('BACKUP_RESTORE', { fileName });
      showToast(`Данные восстановлены из серверной копии ${fileName}`);
      await this.loadDirectories();
      await this.refreshActiveView(false, true);
    } catch (err) {
      showToast(err.message, true);
    }
  }

  async restoreBackup() {
    const input = document.getElementById('backup-file-input');
    const file = input?.files?.[0];
    if (!file) {
      showToast('Выберите JSON-файл резервной копии', true);
      return;
    }
    this.openConfirmModal(
      'Восстановление из резервной копии',
      `Загрузить данные из файла «${file.name}»? Существующие записи с совпадающими идентификаторами будут обновлены.`,
      'Восстановить',
      async () => {
        try {
          const text = await file.text();
          await this.api.sendCommand('BACKUP_RESTORE', { backupJson: text });
          showToast('Данные восстановлены из резервной копии');
          await this.loadDirectories();
          await this.refreshActiveView(false, true);
        } catch (err) {
          showToast(err.message, true);
        }
      }
    );
  }

  resolveNotificationTarget(notif) {
    const type = notif?.notifType || '';
    const title = String(notif?.title || '');
    if (type === 'CONTRACT_EXPIRY') {
      return { view: 'contracts', ticketId: null };
    }
    if (type === 'NEW_CHARGE') {
      return { view: 'billing', ticketId: null };
    }
    if (type === 'TICKET_REPLY') {
      const match = title.match(/#(\d+)/);
      return { view: 'tickets', ticketId: match ? Number(match[1]) : null };
    }
    if (type === 'SYSTEM') {
      const ticketMatch = title.match(/Новое обращение #(\d+)/);
      if (ticketMatch) {
        return { view: 'tickets', ticketId: Number(ticketMatch[1]) };
      }
      if (title.startsWith('Новый документ:')) {
        return { view: 'documents', ticketId: null };
      }
      if (title.startsWith('Договор ')) {
        return { view: 'contracts', ticketId: null };
      }
    }
    return { view: 'dashboard', ticketId: null };
  }

  async navigateFromNotification(notif) {
    if (!notif.read) {
      try {
        await this.api.sendCommand('NOTIFICATION_MARK_READ', { id: notif.id });
        await this.loadNotifications();
      } catch (_) {
        // Игнорируем ошибку отметки прочтения при переходе
      }
    }
    const target = this.resolveNotificationTarget(notif);
    this.closeAllModals();
    await this.switchView(target.view);
    if (target.view === 'tickets' && target.ticketId) {
      const tk = this.state.tickets.find(x => x.id === target.ticketId);
      if (tk) {
        this.openTicketThreadModal(tk);
      }
    }
  }

  openNotificationsModal() {
    this.stopTicketModalPolling();
    const allItems = this.state.notifications || [];
    const onlyUnread = this.state.filters.onlyUnreadNotifs;
    const items = onlyUnread ? allItems.filter(n => !n.read) : allItems;
    const unreadCount = allItems.filter(n => !n.read).length;

    const body = openModal('Уведомления', `
      <div class="form-stack">
        <div style="display:flex; justify-content:space-between; align-items:center; gap:10px; flex-wrap:wrap;">
          <label style="display:flex; align-items:center; gap:6px; font-size:13px;">
            <input id="notif-only-unread" type="checkbox" ${onlyUnread ? 'checked' : ''} />
            Только непрочитанные (${unreadCount})
          </label>
          ${unreadCount > 0 ? '<button id="notif-mark-all-btn" type="button" class="btn btn-outline btn-sm">Прочитать все</button>' : ''}
        </div>
        ${items.length === 0
          ? '<div class="empty-state">Уведомления отсутствуют.</div>'
          : `<div style="display:flex; flex-direction:column; gap:10px;">
              ${items.map(n => `
                <div style="border:1px solid var(--border-hairline); border-radius:8px; padding:12px; opacity:${n.read ? '0.65' : '1'};">
                  <div style="display:flex; justify-content:space-between; align-items:center; gap:10px;">
                    <strong>${escapeHtml(n.title)}</strong>
                    <div style="display:flex; gap:6px; flex-shrink:0;">
                      <button class="btn btn-primary btn-sm" data-goto-notif="${n.id}">Перейти</button>
                      ${n.read ? '<span class="meta-line" style="align-self:center;">Прочитано</span>' : `<button class="btn btn-outline btn-sm" data-read-notif="${n.id}">Прочитать</button>`}
                    </div>
                  </div>
                  <div class="meta-line" style="margin-top:4px;">${escapeHtml(n.message)}</div>
                </div>
              `).join('')}
            </div>`}
      </div>
    `);

    const unreadCheck = body.querySelector('#notif-only-unread');
    if (unreadCheck) {
      unreadCheck.addEventListener('change', (e) => {
        this.state.filters.onlyUnreadNotifs = e.target.checked;
        this.openNotificationsModal();
      });
    }

    const markAllBtn = body.querySelector('#notif-mark-all-btn');
    if (markAllBtn) {
      markAllBtn.addEventListener('click', async () => {
        try {
          await this.api.sendCommand('NOTIFICATION_MARK_ALL_READ');
          await this.loadNotifications();
          this.openNotificationsModal();
          showToast('Все уведомления отмечены прочитанными');
        } catch (err) {
          showToast(err.message, true);
        }
      });
    }

    body.querySelectorAll('[data-goto-notif]').forEach(btn => {
      btn.addEventListener('click', async () => {
        const notif = allItems.find(x => x.id === Number(btn.dataset.gotoNotif));
        if (notif) {
          await this.navigateFromNotification(notif);
        }
      });
    });

    body.querySelectorAll('[data-read-notif]').forEach(btn => {
      btn.addEventListener('click', async () => {
        try {
          await this.api.sendCommand('NOTIFICATION_MARK_READ', { id: Number(btn.dataset.readNotif) });
          await this.loadNotifications();
          this.openNotificationsModal();
        } catch (err) {
          showToast(err.message, true);
        }
      });
    });
  }
}