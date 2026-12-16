import { formatMoney } from '../views/ComponentsView.js';

/**
 * Главный клиентский контроллер (слой Controller в MVC, аналог AppController/InteractiveController в lab7).
 * Связывает MallModel (слой Model) и ShellView (слой View).
 * Не содержит HTML-шаблонов и прямого доступа к сетевым сокетам.
 */
export class AppController {
  constructor(model, view) {
    this.model = model;
    this.view = view;

    this.pollTimer = null;
    this.sessionTimer = null;
    this.ticketModalTimer = null;
    this.activeTicketModalId = null;
    this.activeTicketCommentCount = 0;
    this.activeTicketStatus = null;
    this.searchTimer = null;
    this.refreshSeq = 0;

    this.model.setUnauthorizedHandler((msg) => this.handleSessionExpired(msg));
  }

  init() {
    this.bindAuthEvents();
    this.bindShellEvents();

    const state = this.model.getState();
    this.view.setServerInputs(state.serverIp, state.serverPort);

    if (state.token && state.user) {
      this.enterWorkspace();
    }
  }

  handleSessionExpired(message) {
    const state = this.model.getState();
    if (!state.token) return;
    this.stopPolling();
    this.view.closeAllModals();
    this.model.clearSession();
    this.view.resetAuthFormFields();
    this.view.showAuthScreen();
    this.view.showToast(message || 'Сессия завершена. Выполните вход повторно.', true);
  }

  bindAuthEvents() {
    this.view.bindAuthEvents({
      onPing: async () => {
        const { ip, port } = this.view.getAuthConnectionInputs();
        if (!ip || !port) {
          this.view.setPingStatus('Заполните адрес и порт сервера', 'meta-line status-danger');
          return;
        }
        this.view.setPingStatus('Проверка...', 'meta-line');
        const start = performance.now();
        try {
          await this.model.pingServer(ip, port);
          const elapsed = Math.max(1, Math.round(performance.now() - start));
          this.view.setPingStatus(`Доступен (${elapsed} мс)`, 'meta-line status-ok');
        } catch (_) {
          this.view.setPingStatus('Нет связи с сервером', 'meta-line status-danger');
        }
      },
      onLoginSubmit: async () => {
        const { ip, port, login, password } = this.view.getLoginFormValues();
        this.view.showLoginError('');

        if (!ip || !port || !login || !password) {
          this.view.showLoginError('Заполните логин, пароль и параметры подключения.');
          return;
        }
        try {
          await this.model.login(ip, port, login, password);
          this.view.resetAuthFormFields();
          this.enterWorkspace();
        } catch (err) {
          this.view.showLoginError(err.message);
        }
      }
    });
  }

  bindShellEvents() {
    this.view.bindShellEvents({
      onChangePasswordClick: () => this.openChangePasswordModal(),
      onLogoutClick: async () => {
        await this.model.logout();
        this.stopPolling();
        this.view.closeAllModals();
        this.view.resetAuthFormFields();
        this.view.showAuthScreen();
      },
      onRefreshClick: () => this.refreshActiveView(false, true),
      onConflictReloadClick: () => {
        const state = this.model.getState();
        state.clearConflict();
        this.view.renderConflictBanner(null);
        this.refreshActiveView(false, true);
      },
      onNotificationsClick: () => this.openNotificationsModal(),
      onModalClose: () => {
        this.stopTicketModalPolling();
        this.view.closeAllModals();
      },
      onContentClick: (e) => this.handleContentClick(e),
      onFilterChange: (e) => this.handleFilterChange(e),
      onFilterInput: (e) => this.handleFilterInput(e),
      onFilterKeydown: (e) => {
        if (e.key === 'Enter' && (e.target.id === 'filter-audit-user' || e.target.id === 'filter-audit-action')) {
          e.preventDefault();
          const filters = this.view.getAuditFilterInputs();
          const state = this.model.getState();
          state.filters.auditUser = filters.userLogin;
          state.filters.auditAction = filters.action;
          this.refreshActiveView(false, true);
        }
      }
    });
  }

  async enterWorkspace() {
    const state = this.model.getState();
    this.view.showWorkspace(state.user);
    state.activeView = 'dashboard';
    state.lastRenderSignature = '';
    this.renderNav();

    await this.model.loadDirectories();
    if (!state.token) return;

    await this.refreshActiveView(false, true);
    if (!state.token) return;

    try {
      await this.model.loadNotifications();
      this.view.updateNotificationsBadge(state.notifications.filter(n => !n.read).length);
    } catch (_) {}

    if (state.token) {
      this.startPolling();
    }
  }

  startPolling() {
    this.stopPolling();
    this.pollTimer = setInterval(async () => {
      const state = this.model.getState();
      if (!state.token) return;
      try {
        await this.model.loadNotifications();
        this.view.updateNotificationsBadge(state.notifications.filter(n => !n.read).length);
        if (!state.token) return;
        await this.refreshActiveView(true, false);
      } catch (_) {}
    }, 15000);

    this.sessionTimer = setInterval(async () => {
      const state = this.model.getState();
      if (!state.token) return;
      try {
        await this.model.checkSession();
      } catch (_) {}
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
      const state = this.model.getState();
      if (!state.token || !this.activeTicketModalId) return;
      try {
        const list = await this.model.refreshTickets();
        if (!state.token || !this.activeTicketModalId) return;
        const tk = list.find(x => x.id === this.activeTicketModalId);
        if (!tk) {
          this.view.closeAllModals();
          this.view.showToast('Обращение было удалено', true);
          await this.refreshActiveView(false, true);
          return;
        }
        const comments = tk.comments || [];
        if (comments.length !== this.activeTicketCommentCount || tk.status !== this.activeTicketStatus) {
          this.activeTicketCommentCount = comments.length;
          this.activeTicketStatus = tk.status;
          this.view.updateTicketThreadDom(tk, state.user.role, state.user.id);
        }
      } catch (_) {}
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
    const role = this.model.getState().user?.role;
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
    const state = this.model.getState();
    this.view.renderNav(this.getNavItems(), state.activeView, (viewId) => {
      this.switchView(viewId);
    });
  }

  async switchView(viewId) {
    const state = this.model.getState();
    state.activeView = viewId;
    state.lastRenderSignature = '';
    this.view.closeSidebarMobile();
    this.renderNav();
    await this.refreshActiveView(false, true);
  }

  renderHeaderPrimaryAction() {
    const state = this.model.getState();
    const role = state.user?.role;
    const view = state.activeView;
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

    let btnHtml = '';
    let handlers = {};
    if (view === 'tenants' && role !== 'TENANT') {
      btnHtml = '<button id="primary-cta" class="btn btn-primary btn-sm">Добавить арендатора</button>';
      handlers.onPrimary = () => this.openTenantModal(null);
    } else if (view === 'premises' && role !== 'TENANT') {
      btnHtml = '<button id="primary-cta" class="btn btn-primary btn-sm">Добавить помещение</button>';
      handlers.onPrimary = () => this.openPremiseModal(null);
    } else if (view === 'contracts' && role !== 'TENANT') {
      btnHtml = '<button id="primary-cta" class="btn btn-primary btn-sm">Оформить договор</button>';
      handlers.onPrimary = () => this.openCreateContractModal();
    } else if (view === 'documents') {
      btnHtml = '<button id="primary-cta" class="btn btn-primary btn-sm">Загрузить документ</button>';
      handlers.onPrimary = () => this.openUploadDocumentModal(null);
    } else if (view === 'billing' && role !== 'TENANT') {
      btnHtml = '<button id="secondary-cta" class="btn btn-outline btn-sm">Сформировать за месяц</button>' +
                '<button id="primary-cta" class="btn btn-primary btn-sm">Создать начисление</button>';
      handlers.onSecondary = () => this.openBatchChargeModal();
      handlers.onPrimary = () => this.openCreateChargeModal();
    } else if (view === 'tickets') {
      btnHtml = '<button id="primary-cta" class="btn btn-primary btn-sm">Новое обращение</button>';
      handlers.onPrimary = () => this.openCreateTicketModal();
    } else if (view === 'users' && role === 'ADMIN') {
      btnHtml = '<button id="primary-cta" class="btn btn-primary btn-sm">Создать пользователя</button>';
      handlers.onPrimary = () => this.openUserModal(null);
    } else if (view === 'directories' && role === 'ADMIN') {
      btnHtml = '<button id="primary-cta" class="btn btn-primary btn-sm">Добавить запись</button>';
      handlers.onPrimary = () => this.openDirectoryModal(null);
    }

    this.view.renderHeader(titles[view] || 'Обзор', btnHtml, handlers);
  }

  buildViewSignature(v) {
    const state = this.model.getState();
    const payload = {
      v,
      filters: state.filters,
      premiseMode: state.premiseDisplayMode,
      selectedFloor: state.selectedFloor,
      data: v === 'dashboard' ? state.summary
        : v === 'tenants' ? state.tenants
        : v === 'premises' ? state.premises
        : v === 'contracts' ? state.contracts
        : v === 'documents' ? { docs: state.documents, tenants: state.tenants }
        : v === 'billing' ? state.charges
        : v === 'tickets' ? state.tickets
        : v === 'reports' ? state.reportPreview
        : v === 'users' ? state.users
        : v === 'directories' ? state.directories
        : v === 'audit' ? state.auditLogs
        : v === 'backup' ? state.backups
        : null
    };
    return JSON.stringify(payload);
  }

  async refreshActiveView(silent = false, forceRender = false) {
    const state = this.model.getState();
    this.renderHeaderPrimaryAction();
    this.view.renderConflictBanner(state.conflictMessage);
    const seq = ++this.refreshSeq;
    const v = state.activeView;

    if (silent && (v === 'reports' || v === 'backup')) {
      return;
    }

    try {
      await this.model.refreshActiveViewData();
      if (seq !== this.refreshSeq || !state.token || state.activeView !== v) {
        return;
      }

      const nextSignature = this.buildViewSignature(v);
      const isEditing = this.view.isEditingControlInMain();
      if (silent && !forceRender) {
        if (nextSignature === state.lastRenderSignature || isEditing) {
          return;
        }
      }

      this.view.renderMainWorkspace(state);
      state.lastRenderSignature = nextSignature;
    } catch (err) {
      if (!silent) {
        this.view.showToast(err.message, true);
        this.view.renderConflictBanner(state.conflictMessage);
      }
    }
  }

  scheduleSearchRefresh() {
    if (this.searchTimer) clearTimeout(this.searchTimer);
    this.searchTimer = setTimeout(() => {
      this.searchTimer = null;
      this.refreshActiveView(false, true);
    }, 250);
  }

  handleFilterInput(e) {
    const state = this.model.getState();
    const id = e.target.id;
    if (id === 'filter-tenant-search') {
      state.filters.tenantSearch = e.target.value;
      this.scheduleSearchRefresh();
    } else if (id === 'filter-doc-search') {
      state.filters.docSearch = e.target.value;
      this.scheduleSearchRefresh();
    } else if (id === 'filter-doc-contract') {
      state.filters.docContract = e.target.value;
      this.scheduleSearchRefresh();
    } else if (id === 'filter-audit-user') {
      state.filters.auditUser = e.target.value;
    } else if (id === 'filter-audit-action') {
      state.filters.auditAction = e.target.value;
    }
  }

  handleFilterChange(e) {
    const state = this.model.getState();
    const id = e.target.id;
    if (id === 'filter-tenant-category') { state.filters.tenantCategory = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-tenant-status') { state.filters.tenantStatus = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-premise-status') { state.filters.premiseStatus = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-contract-status') { state.filters.contractStatus = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-doc-type') { state.filters.docType = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-doc-tenant') { state.filters.docTenantId = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-doc-from') { state.filters.docDateFrom = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-doc-to') { state.filters.docDateTo = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-charge-status') { state.filters.chargeStatus = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-only-debtors') { state.filters.onlyDebtors = e.target.checked; this.refreshActiveView(false, true); }
    if (id === 'filter-ticket-status') { state.filters.ticketStatus = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-ticket-priority') { state.filters.ticketPriority = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-audit-from') { state.filters.auditDateFrom = e.target.value; this.refreshActiveView(false, true); }
    if (id === 'filter-audit-to') { state.filters.auditDateTo = e.target.value; this.refreshActiveView(false, true); }
  }

  async handleContentClick(e) {
    const state = this.model.getState();
    if (e.target.id === 'apply-audit-filter-btn') {
      const filters = this.view.getAuditFilterInputs();
      state.filters.auditUser = filters.userLogin;
      state.filters.auditAction = filters.action;
      state.filters.auditDateFrom = filters.dateFrom;
      state.filters.auditDateTo = filters.dateTo;
      await this.refreshActiveView(false, true);
      return;
    }

    const btn = e.target.closest('[data-action]');
    if (!btn) return;
    const action = btn.dataset.action;
    const id = btn.dataset.id ? Number(btn.dataset.id) : null;

    if (action === 'premise-mode') {
      state.premiseDisplayMode = btn.dataset.mode;
      this.view.renderMainWorkspace(state);
      state.lastRenderSignature = this.buildViewSignature('premises');
    } else if (action === 'select-floor') {
      state.selectedFloor = Number(btn.dataset.floor);
      this.view.renderMainWorkspace(state);
      state.lastRenderSignature = this.buildViewSignature('premises');
    } else if (action === 'profile-tenant') {
      const t = state.tenants.find(x => x.id === id);
      if (t) await this.openTenantProfile(t);
    } else if (action === 'edit-tenant') {
      const t = state.tenants.find(x => x.id === id);
      if (t) this.openTenantModal(t);
    } else if (action === 'delete-tenant') {
      const t = state.tenants.find(x => x.id === id);
      this.view.openConfirmModal('Удаление арендатора',
        `Удалить карточку организации «${t?.organizationName || '#' + id}»?`,
        'Удалить', () => this.deleteTenant(id));
    } else if (action === 'edit-premise') {
      const p = state.premises.find(x => x.id === id);
      if (p) this.openPremiseModal(p);
    } else if (action === 'renew-contract') {
      const c = state.contracts.find(x => x.id === id);
      if (c) this.openRenewContractModal(c);
    } else if (action === 'edit-contract') {
      const c = state.contracts.find(x => x.id === id);
      if (c) this.openEditContractModal(c);
    } else if (action === 'terminate-contract') {
      const c = state.contracts.find(x => x.id === id);
      if (c) {
        this.view.openConfirmModal('Расторжение договора',
          `Расторгнуть договор ${c.contractNumber} (${c.tenantName}) и освободить помещение №${c.premiseNumber}?`,
          'Расторгнуть договор', () => this.terminateContract(c));
      }
    } else if (action === 'delete-contract') {
      const c = state.contracts.find(x => x.id === id);
      if (c) {
        this.view.openConfirmModal('Удаление договора',
          `Удалить договор ${c.contractNumber} (${c.tenantName})? Действие необратимо.`,
          'Удалить', () => this.deleteContract(c.id));
      }
    } else if (action === 'preview-doc') {
      await this.previewDocument(id);
    } else if (action === 'download-doc') {
      await this.downloadDocument(id);
    } else if (action === 'versions-doc') {
      await this.openVersionsModal(id);
    } else if (action === 'new-version-doc') {
      const doc = state.documents.find(x => x.id === id);
      if (doc) await this.openUploadDocumentModal(doc);
    } else if (action === 'edit-doc-meta') {
      const doc = state.documents.find(x => x.id === id);
      if (doc) await this.openEditDocumentMetaModal(doc);
    } else if (action === 'invoice-charge') {
      const cp = state.charges.find(x => x.id === id);
      if (cp) this.view.openInvoiceModal(cp);
    } else if (action === 'payment-history') {
      const cp = state.charges.find(x => x.id === id);
      if (cp) this.view.openPaymentHistoryModal(cp);
    } else if (action === 'record-payment') {
      const cp = state.charges.find(x => x.id === id);
      if (cp) this.openPaymentModal(cp);
    } else if (action === 'open-ticket') {
      const tk = state.tickets.find(x => x.id === id);
      if (tk) this.openTicketThreadModal(tk);
    } else if (action === 'edit-ticket-status') {
      const tk = state.tickets.find(x => x.id === id);
      if (tk) await this.openTicketStatusModal(tk);
    } else if (action === 'delete-ticket') {
      const tk = state.tickets.find(x => x.id === id);
      this.view.openConfirmModal('Удаление обращения',
        `Удалить обращение #${id} «${tk?.subject || ''}» и всю переписку по нему?`,
        'Удалить', () => this.deleteTicket(id));
    } else if (action === 'preview-report') {
      this.previewReport(btn.dataset.report);
    } else if (action === 'export-csv') {
      await this.exportCsv(btn.dataset.report);
    } else if (action === 'export-audit-csv') {
      await this.exportAuditCsv();
    } else if (action === 'edit-user') {
      const u = state.users.find(x => x.id === id);
      if (u) await this.openUserModal(u);
    } else if (action === 'toggle-block-user') {
      const u = state.users.find(x => x.id === id);
      if (u) await this.toggleBlockUser(u);
    } else if (action === 'delete-user') {
      const u = state.users.find(x => x.id === id);
      this.view.openConfirmModal('Удаление пользователя',
        `Удалить учётную запись «${u?.login || '#' + id}»? Действие необратимо.`,
        'Удалить', () => this.deleteUser(id));
    } else if (action === 'edit-directory') {
      const d = state.directories.find(x => x.id === id);
      if (d) this.openDirectoryModal(d);
    } else if (action === 'delete-directory') {
      const d = state.directories.find(x => x.id === id);
      this.view.openConfirmModal('Удаление записи справочника',
        `Удалить элемент справочника «${d?.name || '#' + id}»?`,
        'Удалить', () => this.deleteDirectory(id));
    } else if (action === 'create-backup') {
      await this.createBackup();
    } else if (action === 'restore-backup') {
      await this.restoreBackup();
    } else if (action === 'download-server-backup') {
      await this.downloadServerBackup(btn.dataset.file);
    } else if (action === 'restore-server-backup') {
      const fileName = btn.dataset.file;
      this.view.openConfirmModal('Восстановление из серверной копии',
        `Восстановить данные из файла «${fileName}»? Существующие записи будут обновлены.`,
        'Восстановить', () => this.restoreServerBackup(fileName));
    }
  }

  openChangePasswordModal() {
    this.stopTicketModalPolling();
    this.view.openChangePasswordModal(async ({ oldPassword, newPassword, confirmPassword }) => {
      if (newPassword.length < 6) {
        this.view.showToast('Новый пароль должен содержать не менее 6 символов', true);
        return;
      }
      if (newPassword !== confirmPassword) {
        this.view.showToast('Пароли не совпадают', true);
        return;
      }
      try {
        await this.model.changePassword(oldPassword, newPassword);
        this.view.showToast('Пароль успешно изменён');
        this.view.closeAllModals();
      } catch (err) {
        this.view.showToast(err.message, true);
      }
    });
  }

  async openTenantProfile(tenant) {
    this.stopTicketModalPolling();
    try {
      const data = await this.model.loadTenantProfileData(tenant.id);
      this.view.openTenantProfileModal(tenant, data);
    } catch (err) {
      this.view.showToast(err.message, true);
    }
  }

  openTenantModal(tenant) {
    this.stopTicketModalPolling();
    const state = this.model.getState();
    const categories = state.directories.filter(
      d => d.dirType === 'BUSINESS_CATEGORY' && (d.active !== false || d.name === tenant?.businessCategory)
    );
    this.view.openTenantModal(tenant, categories, async (payload) => {
      const phoneDigits = String(payload.phone || '').replace(/\D/g, '');
      if (phoneDigits.length < 10 || phoneDigits.length > 15) {
        this.view.showToast('Некорректный номер телефона (ожидается от 10 до 15 цифр)', true);
        return;
      }
      try {
        if (tenant) {
          payload.id = tenant.id;
          payload.version = tenant.version;
          await this.model.updateTenant(payload);
          this.view.showToast('Карточка арендатора обновлена');
        } else {
          await this.model.createTenant(payload);
          this.view.showToast('Арендатор добавлен');
        }
        this.view.closeAllModals();
        await this.refreshActiveView(false, true);
      } catch (err) {
        this.view.showToast(err.message, true);
        this.view.renderConflictBanner(state.conflictMessage);
      }
    });
  }

  async deleteTenant(id) {
    try {
      await this.model.deleteTenant(id);
      this.view.showToast('Арендатор удалён');
      await this.refreshActiveView(false, true);
    } catch (err) {
      this.view.showToast(err.message, true);
    }
  }

  openPremiseModal(premise) {
    this.stopTicketModalPolling();
    const state = this.model.getState();
    const purposes = state.directories.filter(
      d => d.dirType === 'PREMISE_PURPOSE' && (d.active !== false || d.name === premise?.purpose)
    );
    this.view.openPremiseModal(premise, purposes, async (payload) => {
      const monthly = Math.round(payload.areaSqm * payload.baseRatePerSqm * 100) / 100;
      if (!(payload.areaSqm > 0) || payload.areaSqm > 100000) {
        this.view.showToast('Площадь должна быть от 0.1 до 100 000 м²', true);
        return;
      }
      if (!Number.isFinite(payload.baseRatePerSqm) || payload.baseRatePerSqm < 0 || monthly > 1000000000) {
        this.view.showToast('Ставка или месячная плата превышает лимит 1 000 000 000 ₽', true);
        return;
      }
      payload.monthlyRate = monthly;
      try {
        if (premise) {
          payload.id = premise.id;
          payload.version = premise.version;
          await this.model.updatePremise(payload);
          this.view.showToast('Помещение обновлено');
        } else {
          await this.model.createPremise(payload);
          this.view.showToast('Помещение добавлено');
        }
        this.view.closeAllModals();
        await this.refreshActiveView(false, true);
      } catch (err) {
        this.view.showToast(err.message, true);
        this.view.renderConflictBanner(state.conflictMessage);
      }
    });
  }

  validateContractDates(startDate, endDate) {
    const maxYear = new Date().getFullYear() + 20;
    const startYear = Number(String(startDate || '').slice(0, 4));
    const endYear = Number(String(endDate || '').slice(0, 4));
    if (!Number.isFinite(startYear) || startYear < 2000) return 'Год начала договора не может быть раньше 2000';
    if (!Number.isFinite(endYear) || endYear > maxYear) return `Год окончания аренды не может превышать ${maxYear}`;
    if (endDate < startDate) return 'Дата окончания не может быть раньше даты начала';
    return null;
  }

  async openCreateContractModal() {
    this.stopTicketModalPolling();
    try {
      const [tenants, premises] = await Promise.all([
        this.model.listTenants({ status: 'ACTIVE' }),
        this.model.listPremises({ status: 'FREE' })
      ]);
      if (!tenants.length || !premises.length) {
        this.view.showToast(!tenants.length ? 'Нет активных арендаторов' : 'Нет свободных помещений', true);
        return;
      }
      this.view.openCreateContractModal(tenants, premises, async (payload) => {
        const dateErr = this.validateContractDates(payload.startDate, payload.endDate);
        if (dateErr) {
          this.view.showToast(dateErr, true);
          return;
        }
        if (!(payload.monthlyRent > 0) || payload.monthlyRent > 1000000000) {
          this.view.showToast('Арендная плата должна быть больше 0 и не превышать 1 000 000 000 ₽', true);
          return;
        }
        try {
          payload.status = 'ACTIVE';
          await this.model.createContract(payload);
          this.view.showToast('Договор аренды оформлен');
          this.view.closeAllModals();
          await this.refreshActiveView(false, true);
        } catch (err) {
          this.view.showToast(err.message, true);
        }
      });
    } catch (err) {
      this.view.showToast(err.message, true);
    }
  }

  openEditContractModal(contract) {
    this.stopTicketModalPolling();
    const state = this.model.getState();
    this.view.openEditContractModal(contract, async (payload) => {
      const dateErr = this.validateContractDates(payload.startDate, payload.endDate);
      if (dateErr) {
        this.view.showToast(dateErr, true);
        return;
      }
      if (!(payload.monthlyRent > 0) || payload.monthlyRent > 1000000000) {
        this.view.showToast('Арендная плата должна быть больше 0 и не превышать 1 000 000 000 ₽', true);
        return;
      }
      try {
        payload.id = contract.id;
        payload.version = contract.version;
        await this.model.updateContract(payload);
        this.view.showToast('Договор обновлён');
        this.view.closeAllModals();
        await this.refreshActiveView(false, true);
      } catch (err) {
        this.view.showToast(err.message, true);
        this.view.renderConflictBanner(state.conflictMessage);
      }
    });
  }

  openRenewContractModal(contract) {
    this.stopTicketModalPolling();
    const state = this.model.getState();
    const curEnd = new Date(contract.endDate);
    const defaultNewEnd = Number.isNaN(curEnd.getTime())
      ? contract.endDate
      : new Date(curEnd.setFullYear(curEnd.getFullYear() + 1)).toISOString().slice(0, 10);

    this.view.openRenewContractModal(contract, defaultNewEnd, async (payload) => {
      const dateErr = this.validateContractDates(contract.startDate, payload.newEndDate);
      if (dateErr) {
        this.view.showToast(dateErr, true);
        return;
      }
      if (payload.newEndDate <= contract.endDate) {
        this.view.showToast(`Новая дата окончания должна быть позже текущей (${contract.endDate})`, true);
        return;
      }
      if (!(payload.monthlyRent > 0) || payload.monthlyRent > 1000000000) {
        this.view.showToast('Арендная плата должна быть больше 0 и не более 1 000 000 000 ₽', true);
        return;
      }
      try {
        payload.id = contract.id;
        payload.version = contract.version;
        await this.model.renewContract(payload);
        this.view.showToast(`Договор продлён до ${payload.newEndDate}`);
        this.view.closeAllModals();
        await this.refreshActiveView(false, true);
      } catch (err) {
        this.view.showToast(err.message, true);
        this.view.renderConflictBanner(state.conflictMessage);
      }
    });
  }

  async terminateContract(contract) {
    const state = this.model.getState();
    try {
      await this.model.terminateContract(contract.id, contract.version);
      this.view.showToast(`Договор ${contract.contractNumber} расторгнут`);
      await this.refreshActiveView(false, true);
    } catch (err) {
      this.view.showToast(err.message, true);
      this.view.renderConflictBanner(state.conflictMessage);
    }
  }

  async deleteContract(id) {
    try {
      await this.model.deleteContract(id);
      this.view.showToast('Договор удалён');
      await this.refreshActiveView(false, true);
    } catch (err) {
      this.view.showToast(err.message, true);
    }
  }

  async openUploadDocumentModal(existingDoc) {
    this.stopTicketModalPolling();
    const state = this.model.getState();
    try {
      const isTenant = state.user?.role === 'TENANT';
      const docTypes = state.directories.filter(d => d.dirType === 'DOCUMENT_TYPE' && d.active !== false);
      const tenants = isTenant || existingDoc ? [] : await this.model.listTenants({});
      const contracts = existingDoc ? [] : await this.model.listContracts({});

      if (!isTenant && !existingDoc && !tenants.length) {
        this.view.showToast('Сначала добавьте хотя бы одного арендатора', true);
        return;
      }

      this.view.openUploadDocumentModal({
        existingDoc,
        isTenant,
        docTypes,
        tenants,
        contracts,
        maxUploadBytes: this.model.getMaxUploadBytes(),
        onSubmit: async (form) => {
          if (!form.file || form.file.size === 0) {
            this.view.showToast('Выберите непустой файл', true);
            return;
          }
          if (form.file.size > this.model.getMaxUploadBytes()) {
            this.view.showToast(`Файл превышает лимит (${Math.round(this.model.getMaxUploadBytes() / (1024 * 1024))} МБ)`, true);
            return;
          }
          try {
            await this.model.uploadDocument(form.file, {
              docType: form.docType,
              title: form.title,
              tenantId: existingDoc ? existingDoc.tenantId : (isTenant ? state.user.tenantId : form.tenantId),
              contractId: form.contractId,
              existingDocumentId: existingDoc ? existingDoc.id : null,
              comment: form.comment
            }, form.setProgress);

            this.view.showToast(existingDoc ? 'Новая версия загружена' : 'Документ сохранён');
            this.view.closeAllModals();
            await this.refreshActiveView(false, true);
          } catch (err) {
            this.view.showToast(err.message, true);
            this.view.renderConflictBanner(state.conflictMessage);
          }
        }
      });
    } catch (err) {
      this.view.showToast(err.message, true);
    }
  }

  async openEditDocumentMetaModal(doc) {
    this.stopTicketModalPolling();
    const state = this.model.getState();
    try {
      const docTypes = state.directories.filter(
        d => d.dirType === 'DOCUMENT_TYPE' && (d.active !== false || d.name === doc.docType)
      );
      const allContracts = await this.model.listContracts({ tenantId: doc.tenantId });
      const contracts = allContracts.filter(c => Number(c.tenantId) === Number(doc.tenantId));

      this.view.openEditDocumentModal(doc, docTypes, contracts, async (payload) => {
        try {
          payload.id = doc.id;
          payload.version = doc.version;
          await this.model.updateDocumentMeta(payload);
          this.view.showToast('Метаданные документа обновлены');
          this.view.closeAllModals();
          await this.refreshActiveView(false, true);
        } catch (err) {
          this.view.showToast(err.message, true);
          this.view.renderConflictBanner(state.conflictMessage);
        }
      });
    } catch (err) {
      this.view.showToast(err.message, true);
    }
  }

  async previewDocument(docId, versionNumber = null) {
    this.stopTicketModalPolling();
    try {
      const { blob, fileName, mimeType } = await this.model.fetchDocumentBlob(docId, versionNumber);
      const lower = (fileName || '').toLowerCase();
      let textContent = null;
      if (mimeType.startsWith('text/') || mimeType === 'application/json' || /\.(txt|csv|json|xml|log)$/.test(lower)) {
        textContent = await blob.text();
      }

      this.view.openDocumentPreviewModal({
        blob,
        fileName,
        mimeType,
        textContent,
        onDownload: () => this.downloadDocument(docId, versionNumber)
      });
    } catch (err) {
      this.view.showToast(err.message, true);
    }
  }

  async downloadDocument(docId, versionNumber = null) {
    try {
      await this.model.downloadDocument(docId, versionNumber);
      this.view.showToast('Файл скачан');
    } catch (err) {
      this.view.showToast(err.message, true);
    }
  }

  async openVersionsModal(docId) {
    this.stopTicketModalPolling();
    try {
      const versions = await this.model.listDocumentVersions(docId);
      this.view.openVersionsModal(docId, versions, {
        onPreview: (id, ver) => this.previewDocument(id, ver),
        onDownload: (id, ver) => this.downloadDocument(id, ver)
      });
    } catch (err) {
      this.view.showToast(err.message, true);
    }
  }

  async openCreateChargeModal() {
    this.stopTicketModalPolling();
    try {
      const contracts = await this.model.listContracts({ status: 'ACTIVE' });
      if (!contracts.length) {
        this.view.showToast('Нет действующих договоров для выставления счёта', true);
        return;
      }
      this.view.openCreateChargeModal(contracts, async (payload) => {
        if (!(payload.chargeAmount > 0) || payload.chargeAmount > 1000000000) {
          this.view.showToast('Сумма начисления должна быть от 0.01 до 1 000 000 000 ₽', true);
          return;
        }
        try {
          await this.model.createCharge(payload);
          this.view.showToast('Начисление сформировано');
          this.view.closeAllModals();
          await this.refreshActiveView(false, true);
        } catch (err) {
          this.view.showToast(err.message, true);
        }
      });
    } catch (err) {
      this.view.showToast(err.message, true);
    }
  }

  openBatchChargeModal() {
    this.stopTicketModalPolling();
    this.view.openBatchChargeModal(async (payload) => {
      try {
        const res = await this.model.createBatchCharges(payload);
        this.view.showToast(`Создано начислений: ${res.createdCount} (пропущено: ${res.skippedCount})`);
        this.view.closeAllModals();
        await this.refreshActiveView(false, true);
      } catch (err) {
        this.view.showToast(err.message, true);
      }
    });
  }

  openPaymentModal(cp) {
    this.stopTicketModalPolling();
    const state = this.model.getState();
    const debt = Number(cp.debtAmount || 0);
    this.view.openPaymentModal(cp, async (payload) => {
      if (!(payload.paymentAmount > 0) || payload.paymentAmount > 1000000000) {
        this.view.showToast('Сумма платежа должна быть больше 0', true);
        return;
      }
      if (payload.paymentAmount > debt + 0.009) {
        const overpay = Math.round((payload.paymentAmount - debt) * 100) / 100;
        this.view.showToast(`Переплата на ${formatMoney(overpay)}: сумма превышает остаток (${formatMoney(debt)})`, true);
        return;
      }
      try {
        payload.id = cp.id;
        payload.version = cp.version;
        const updated = await this.model.recordPayment(payload);
        if (Number(updated?.debtAmount || 0) > 0.009) {
          this.view.showToast(`Платёж учтён. Остаток долга: ${formatMoney(updated.debtAmount)}`);
        } else {
          this.view.showToast('Счёт полностью оплачен');
        }
        this.view.closeAllModals();
        await this.refreshActiveView(false, true);
      } catch (err) {
        this.view.showToast(err.message, true);
        this.view.renderConflictBanner(state.conflictMessage);
      }
    });
  }

  async openCreateTicketModal() {
    this.stopTicketModalPolling();
    const state = this.model.getState();
    try {
      const isTenant = state.user?.role === 'TENANT';
      const tenants = isTenant ? [] : await this.model.listTenants({});
      if (!isTenant && !tenants.length) {
        this.view.showToast('Нет зарегистрированных арендаторов', true);
        return;
      }
      this.view.openCreateTicketModal(isTenant, tenants, async (payload) => {
        try {
          if (isTenant) payload.tenantId = state.user.tenantId;
          await this.model.createTicket(payload);
          this.view.showToast('Обращение зарегистрировано');
          this.view.closeAllModals();
          await this.refreshActiveView(false, true);
        } catch (err) {
          this.view.showToast(err.message, true);
        }
      });
    } catch (err) {
      this.view.showToast(err.message, true);
    }
  }

  openTicketThreadModal(tk) {
    const state = this.model.getState();
    this.activeTicketModalId = tk.id;
    this.activeTicketCommentCount = (tk.comments || []).length;
    this.activeTicketStatus = tk.status;

    this.view.openTicketThreadModal(tk, state.user.role, state.user.id, {
      onSendComment: async (msg) => {
        try {
          await this.model.addTicketComment(tk.id, msg);
          this.view.showToast('Комментарий отправлен');
          await this.refreshActiveView(false, true);
          const updated = state.tickets.find(x => x.id === tk.id);
          if (updated) {
            this.activeTicketCommentCount = (updated.comments || []).length;
            this.activeTicketStatus = updated.status;
            this.view.updateTicketThreadDom(updated, state.user.role, state.user.id);
          }
        } catch (err) {
          this.view.showToast(err.message, true);
        }
      },
      onDeleteComment: async (commentId) => {
        try {
          await this.model.deleteTicketComment(commentId);
          this.view.showToast('Комментарий удалён');
          await this.refreshActiveView(false, true);
          const updated = state.tickets.find(x => x.id === tk.id);
          if (updated) {
            this.activeTicketCommentCount = (updated.comments || []).length;
            this.activeTicketStatus = updated.status;
            this.view.updateTicketThreadDom(updated, state.user.role, state.user.id);
          }
        } catch (err) {
          this.view.showToast(err.message, true);
        }
      }
    });

    this.startTicketModalPolling();
  }

  async openTicketStatusModal(tk) {
    this.stopTicketModalPolling();
    const state = this.model.getState();
    try {
      const allUsers = state.users.length ? state.users : await this.model.api.sendCommand('USER_LIST');
      const staffUsers = allUsers.filter(u => u.role === 'STAFF' || u.role === 'ADMIN');

      this.view.openTicketStatusModal(tk, staffUsers, async (payload) => {
        try {
          payload.id = tk.id;
          payload.version = tk.version;
          await this.model.updateTicket(payload);
          this.view.showToast('Статус обращения обновлён');
          this.view.closeAllModals();
          await this.refreshActiveView(false, true);
        } catch (err) {
          this.view.showToast(err.message, true);
          this.view.renderConflictBanner(state.conflictMessage);
        }
      });
    } catch (err) {
      this.view.showToast(err.message, true);
    }
  }

  async deleteTicket(id) {
    try {
      await this.model.deleteTicket(id);
      this.view.showToast('Обращение удалено');
      await this.refreshActiveView(false, true);
    } catch (err) {
      this.view.showToast(err.message, true);
    }
  }

  previewReport(reportType) {
    const state = this.model.getState();
    const type = String(reportType || '').toUpperCase();

    if (type === 'OCCUPANCY') {
      const premises = state.premises || [];
      const occupied = premises.filter(p => p.status === 'OCCUPIED').length;
      const free = premises.filter(p => p.status === 'FREE').length;
      const maintenance = premises.filter(p => p.status === 'MAINTENANCE').length;
      const totalArea = premises.reduce((sum, p) => sum + Number(p.areaSqm || 0), 0);
      const occupiedArea = premises.filter(p => p.status === 'OCCUPIED').reduce((sum, p) => sum + Number(p.areaSqm || 0), 0);

      state.reportPreview = {
        reportType: 'OCCUPANCY',
        summary: {
          totalCount: premises.length,
          occupiedCount: occupied,
          freeCount: free,
          maintenanceCount: maintenance,
          totalAreaSqm: totalArea,
          occupiedAreaSqm: occupiedArea
        },
        rows: premises
      };
    } else if (type === 'CONTRACTS') {
      const contracts = state.contracts || [];
      const active = contracts.filter(c => c.status === 'ACTIVE').length;
      const rent = contracts.filter(c => c.status === 'ACTIVE').reduce((sum, c) => sum + Number(c.monthlyRent || 0), 0);

      state.reportPreview = {
        reportType: 'CONTRACTS',
        summary: {
          totalCount: contracts.length,
          activeCount: active,
          activeMonthlyRent: rent
        },
        rows: contracts
      };
    } else if (type === 'DEBT') {
      const charges = state.charges || [];
      const byTenant = new Map();
      let totalCharged = 0;
      let totalPaid = 0;
      let totalDebt = 0;

      for (const cp of charges) {
        let row = byTenant.get(cp.tenantId);
        if (!row) {
          row = {
            tenantId: cp.tenantId,
            tenantName: cp.tenantName,
            charged: 0,
            paid: 0,
            debt: 0
          };
          byTenant.set(cp.tenantId, row);
        }
        row.charged += Number(cp.chargeAmount || 0);
        row.paid += Number(cp.paidAmount || 0);
        row.debt += Number(cp.debtAmount || 0);
        totalCharged += Number(cp.chargeAmount || 0);
        totalPaid += Number(cp.paidAmount || 0);
        totalDebt += Number(cp.debtAmount || 0);
      }

      state.reportPreview = {
        reportType: 'DEBT',
        summary: {
          tenantsCount: byTenant.size,
          totalCharged,
          totalPaid,
          totalDebt
        },
        rows: Array.from(byTenant.values())
      };
    }

    this.view.renderMainWorkspace(state);
    state.lastRenderSignature = this.buildViewSignature('reports');
  }

  async exportCsv(reportType) {
    try {
      const res = await this.model.exportReportCsv(reportType);
      this.view.downloadTextFile(res.fileName, res.csvContent);
      this.view.showToast(`Отчёт ${res.fileName} сформирован`);
    } catch (err) {
      this.view.showToast(err.message, true);
    }
  }

  async exportAuditCsv() {
    try {
      const res = await this.model.exportAuditCsv();
      this.view.downloadTextFile(res.fileName, res.csvContent);
      this.view.showToast(`Журнал ${res.fileName} экспортирован`);
    } catch (err) {
      this.view.showToast(err.message, true);
    }
  }

  async openUserModal(user) {
    this.stopTicketModalPolling();
    const state = this.model.getState();
    try {
      const tenants = await this.model.listTenants({});
      this.view.openUserModal(user, state.user.id, tenants, async (payload) => {
        if (payload.role === 'TENANT' && !payload.tenantId) {
          this.view.showToast('Для роли «Арендатор» выберите организацию', true);
          return;
        }
        try {
          if (user) {
            payload.id = user.id;
            payload.version = user.version;
            await this.model.updateUser(payload);
            this.view.showToast('Пользователь обновлён');
          } else {
            await this.model.createUser(payload);
            this.view.showToast('Пользователь создан');
          }
          this.view.closeAllModals();
          await this.refreshActiveView(false, true);
        } catch (err) {
          this.view.showToast(err.message, true);
          this.view.renderConflictBanner(state.conflictMessage);
        }
      });
    } catch (err) {
      this.view.showToast(err.message, true);
    }
  }

  async toggleBlockUser(user) {
    const state = this.model.getState();
    try {
      await this.model.updateUser({
        id: user.id,
        version: user.version,
        blocked: !user.blocked
      });
      this.view.showToast(user.blocked ? 'Пользователь разблокирован' : 'Пользователь заблокирован');
      await this.refreshActiveView(false, true);
    } catch (err) {
      this.view.showToast(err.message, true);
      this.view.renderConflictBanner(state.conflictMessage);
    }
  }

  async deleteUser(id) {
    try {
      await this.model.deleteUser(id);
      this.view.showToast('Пользователь удалён');
      await this.refreshActiveView(false, true);
    } catch (err) {
      this.view.showToast(err.message, true);
    }
  }

  openDirectoryModal(item) {
    this.stopTicketModalPolling();
    const state = this.model.getState();
    this.view.openDirectoryModal(item, async (payload) => {
      try {
        if (item) {
          payload.id = item.id;
          payload.version = item.version;
          await this.model.updateDirectory(payload);
          this.view.showToast('Справочник обновлён');
        } else {
          await this.model.createDirectory(payload);
          this.view.showToast('Запись добавлена');
        }
        this.view.closeAllModals();
        await this.refreshActiveView(false, true);
      } catch (err) {
        this.view.showToast(err.message, true);
        this.view.renderConflictBanner(state.conflictMessage);
      }
    });
  }

  async deleteDirectory(id) {
    try {
      await this.model.deleteDirectory(id);
      this.view.showToast('Запись справочника удалена');
      await this.refreshActiveView(false, true);
    } catch (err) {
      this.view.showToast(err.message, true);
    }
  }

  async createBackup() {
    try {
      const res = await this.model.createBackup();
      this.view.downloadTextFile(res.fileName, res.backupJson, 'application/json;charset=utf-8');
      this.view.showToast('Резервная копия создана и скачана');
      await this.refreshActiveView(false, true);
    } catch (err) {
      this.view.showToast(err.message, true);
    }
  }

  async downloadServerBackup(fileName) {
    try {
      const res = await this.model.downloadServerBackup(fileName);
      this.view.downloadTextFile(res.fileName, res.backupJson, 'application/json;charset=utf-8');
      this.view.showToast(`Копия ${res.fileName} скачана`);
    } catch (err) {
      this.view.showToast(err.message, true);
    }
  }

  async restoreServerBackup(fileName) {
    try {
      await this.model.restoreBackupFromFile(fileName);
      this.view.showToast(`Данные восстановлены из серверной копии ${fileName}`);
      await this.model.loadDirectories();
      await this.refreshActiveView(false, true);
    } catch (err) {
      this.view.showToast(err.message, true);
    }
  }

  async restoreBackup() {
    const file = this.view.getBackupFileSelected();
    if (!file) {
      this.view.showToast('Выберите JSON-файл резервной копии', true);
      return;
    }
    this.view.openConfirmModal('Восстановление данных',
      `Восстановить данные из файла «${file.name}»? Совпадающие записи будут обновлены.`,
      'Восстановить', async () => {
        try {
          const text = await file.text();
          await this.model.restoreBackupFromJson(text);
          this.view.showToast('Данные восстановлены из резервной копии');
          await this.model.loadDirectories();
          await this.refreshActiveView(false, true);
        } catch (err) {
          this.view.showToast(err.message, true);
        }
      });
  }

  resolveNotificationTarget(notif) {
    const type = notif?.notifType || '';
    const title = String(notif?.title || '');
    if (type === 'CONTRACT_EXPIRY') return { view: 'contracts', ticketId: null };
    if (type === 'NEW_CHARGE') return { view: 'billing', ticketId: null };
    if (type === 'TICKET_REPLY') {
      const m = title.match(/#(\d+)/);
      return { view: 'tickets', ticketId: m ? Number(m[1]) : null };
    }
    if (type === 'SYSTEM') {
      const m = title.match(/Новое обращение #(\d+)/);
      if (m) return { view: 'tickets', ticketId: Number(m[1]) };
      if (title.startsWith('Новый документ:')) return { view: 'documents', ticketId: null };
      if (title.startsWith('Договор ')) return { view: 'contracts', ticketId: null };
    }
    return { view: 'dashboard', ticketId: null };
  }

  async navigateFromNotification(notif) {
    if (!notif.read) {
      try {
        await this.model.markNotificationRead(notif.id);
        this.view.updateNotificationsBadge(this.model.getState().notifications.filter(n => !n.read).length);
      } catch (_) {}
    }
    const target = this.resolveNotificationTarget(notif);
    this.view.closeAllModals();
    await this.switchView(target.view);
    if (target.view === 'tickets' && target.ticketId) {
      const tk = this.model.getState().tickets.find(x => x.id === target.ticketId);
      if (tk) this.openTicketThreadModal(tk);
    }
  }

  openNotificationsModal() {
    this.stopTicketModalPolling();
    const state = this.model.getState();
    const items = state.notifications || [];
    this.view.openNotificationsModal(items, {
      onGotoNotif: (id) => {
        const notif = items.find(x => x.id === id);
        if (notif) this.navigateFromNotification(notif);
      },
      onReadNotif: async (id) => {
        try {
          await this.model.markNotificationRead(id);
          this.view.updateNotificationsBadge(state.notifications.filter(n => !n.read).length);
          this.openNotificationsModal();
        } catch (err) {
          this.view.showToast(err.message, true);
        }
      },
      onReadAllNotifs: async () => {
        try {
          await this.model.markAllNotificationsRead();
          this.view.updateNotificationsBadge(0);
          this.openNotificationsModal();
          this.view.showToast('Все уведомления отмечены как прочитанные');
        } catch (err) {
          this.view.showToast(err.message, true);
        }
      }
    });
  }
}