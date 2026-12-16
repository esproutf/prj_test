import { closeModal, escapeHtml, formatBytes, formatDate, openModal, roleTitle, showToast, statusLabel, triggerTextDownload } from '../views/ComponentsView.js';
import { renderWorkspaceView } from '../views/WorkspaceViews.js';

/**
 * Главный контроллер клиентского приложения (слой Controller в клиентском MVC).
 */
export class AppController {
  constructor(state, api) {
    this.state = state;
    this.api = api;
    this.pollTimer = null;
    this.searchTimer = null;
    this.refreshSeq = 0;

    this.api.onUnauthorized = (msg) => this.handleSessionExpired(msg);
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

  handleSessionExpired(message) {
    if (!this.state.token) return;
    this.stopPolling();
    closeModal();
    this.state.clearSession();
    document.getElementById('app-shell').classList.add('hidden');
    document.getElementById('auth-screen').classList.remove('hidden');
    showToast(message || 'Сессия истекла. Выполните вход повторно.', true);
  }

  bindAuthEvents() {
    document.querySelectorAll('.demo-btn').forEach(btn => {
      btn.addEventListener('click', () => {
        document.getElementById('login-input').value = btn.dataset.login;
        document.getElementById('password-input').value = btn.dataset.pass;
      });
    });

    document.getElementById('login-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const ip = document.getElementById('server-ip').value.trim();
      const port = document.getElementById('server-port').value.trim();
      const login = document.getElementById('login-input').value.trim();
      const password = document.getElementById('password-input').value;
      const errBox = document.getElementById('login-error');
      errBox.classList.add('hidden');

      if (!ip || !port || !login || !password) {
        errBox.textContent = 'Заполните IP-адрес, порт, логин и пароль.';
        errBox.classList.remove('hidden');
        return;
      }

      this.state.setConnection(ip, port);
      try {
        const res = await this.api.sendCommand('LOGIN', { login, password });
        this.state.setSession(res.token, res.user);
        this.enterWorkspace();
      } catch (err) {
        errBox.textContent = err.message;
        errBox.classList.remove('hidden');
      }
    });
  }

  bindShellEvents() {
    document.getElementById('logout-btn').addEventListener('click', async () => {
      try {
        await this.api.sendCommand('LOGOUT');
      } catch (_) {
        // Игнорируем сетевую ошибку при выходе
      }
      this.stopPolling();
      closeModal();
      this.state.clearSession();
      document.getElementById('app-shell').classList.add('hidden');
      document.getElementById('auth-screen').classList.remove('hidden');
    });

    document.getElementById('refresh-btn').addEventListener('click', () => this.refreshActiveView());
    document.getElementById('conflict-reload-btn').addEventListener('click', () => {
      this.state.clearConflict();
      this.renderConflictBanner();
      this.refreshActiveView();
    });
    document.getElementById('notifications-btn').addEventListener('click', () => this.openNotificationsModal());
    document.getElementById('modal-close-btn').addEventListener('click', closeModal);
    document.getElementById('modal-backdrop').addEventListener('click', (e) => {
      if (e.target.id === 'modal-backdrop') closeModal();
    });
    document.addEventListener('keydown', (e) => {
      if (e.key === 'Escape' && !document.getElementById('modal-backdrop').classList.contains('hidden')) {
        closeModal();
      }
    });

    document.getElementById('sidebar-open-btn').addEventListener('click', () => {
      document.getElementById('sidebar').classList.add('open');
    });
    document.getElementById('sidebar-close-btn').addEventListener('click', () => {
      document.getElementById('sidebar').classList.remove('open');
    });

    document.getElementById('main-content').addEventListener('click', (e) => this.handleContentClick(e));
    document.getElementById('main-content').addEventListener('change', (e) => this.handleFilterChange(e));
    document.getElementById('main-content').addEventListener('input', (e) => {
      if (e.target.id === 'filter-tenant-search') {
        this.state.filters.tenantSearch = e.target.value;
        this.scheduleSearchRefresh();
      } else if (e.target.id === 'filter-doc-search') {
        this.state.filters.docSearch = e.target.value;
        this.scheduleSearchRefresh();
      } else if (e.target.id === 'filter-doc-contract') {
        this.state.filters.docContract = e.target.value;
        this.scheduleSearchRefresh();
      }
    });
  }

  scheduleSearchRefresh() {
    if (this.searchTimer) {
      clearTimeout(this.searchTimer);
    }
    this.searchTimer = setTimeout(() => {
      this.searchTimer = null;
      this.refreshActiveView();
    }, 250);
  }

  async enterWorkspace() {
    document.getElementById('auth-screen').classList.add('hidden');
    document.getElementById('app-shell').classList.remove('hidden');
    document.getElementById('sidebar-endpoint').textContent = `${this.state.serverIp}:${this.state.serverPort}`;
    document.getElementById('sidebar-user-name').textContent = this.state.user.fullName;
    document.getElementById('sidebar-user-role').textContent = roleTitle(this.state.user.role);

    this.state.activeView = 'dashboard';
    this.renderNav();
    await this.loadDirectories();
    await this.refreshActiveView();
    try {
      await this.loadNotifications();
    } catch (_) {
      // Фоновые уведомления повторятся по таймеру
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
        await this.refreshActiveView(true);
      } catch (_) {
        // Тихое обновление при фоновом опросе
      }
    }, 15000);
  }

  stopPolling() {
    if (this.pollTimer) {
      clearInterval(this.pollTimer);
      this.pollTimer = null;
    }
    if (this.searchTimer) {
      clearTimeout(this.searchTimer);
      this.searchTimer = null;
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
        this.state.activeView = btn.dataset.view;
        document.getElementById('sidebar').classList.remove('open');
        this.renderNav();
        this.refreshActiveView();
      });
    });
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
    if (view === 'billing' && role !== 'TENANT') btnHtml = '<button id="primary-cta" class="btn btn-primary btn-sm">Создать начисление</button>';
    if (view === 'tickets') btnHtml = '<button id="primary-cta" class="btn btn-primary btn-sm">Новое обращение</button>';
    if (view === 'users' && role === 'ADMIN') btnHtml = '<button id="primary-cta" class="btn btn-primary btn-sm">Создать пользователя</button>';
    if (view === 'directories' && role === 'ADMIN') btnHtml = '<button id="primary-cta" class="btn btn-primary btn-sm">Добавить запись</button>';

    slot.innerHTML = btnHtml;
    const cta = document.getElementById('primary-cta');
    if (cta) {
      cta.addEventListener('click', () => this.handlePrimaryAction());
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

  async refreshActiveView(silent = false) {
    this.renderHeaderPrimaryAction();
    this.renderConflictBanner();
    const seq = ++this.refreshSeq;
    const v = this.state.activeView;
    try {
      if (v === 'dashboard') {
        this.state.summary = await this.api.sendCommand('DASHBOARD_SUMMARY');
      } else if (v === 'tenants') {
        this.state.tenants = await this.api.sendCommand('TENANT_LIST', {
          search: this.state.filters.tenantSearch,
          status: this.state.filters.tenantStatus
        });
      } else if (v === 'premises') {
        this.state.premises = await this.api.sendCommand('PREMISE_LIST', {
          status: this.state.filters.premiseStatus
        });
      } else if (v === 'contracts') {
        this.state.contracts = await this.api.sendCommand('CONTRACT_LIST', {
          status: this.state.filters.contractStatus
        });
      } else if (v === 'documents') {
        this.state.documents = await this.api.sendCommand('DOCUMENT_LIST', {
          docType: this.state.filters.docType,
          search: this.state.filters.docSearch,
          contractNumber: this.state.filters.docContract
        });
      } else if (v === 'billing') {
        this.state.charges = await this.api.sendCommand('CHARGE_LIST', {
          onlyDebtors: this.state.filters.onlyDebtors
        });
      } else if (v === 'tickets') {
        this.state.tickets = await this.api.sendCommand('TICKET_LIST', {
          status: this.state.filters.ticketStatus
        });
      } else if (v === 'users') {
        this.state.users = await this.api.sendCommand('USER_LIST');
      } else if (v === 'directories') {
        await this.loadDirectories();
      } else if (v === 'audit') {
        this.state.auditLogs = await this.api.sendCommand('AUDIT_LIST', {
          userLogin: this.state.filters.auditUser,
          action: this.state.filters.auditAction
        });
      }

      if (seq !== this.refreshSeq || !this.state.token || this.state.activeView !== v) {
        return;
      }

      const activeEl = document.activeElement;
      const activeId = activeEl?.id || null;
      const selStart = activeEl && 'selectionStart' in activeEl ? activeEl.selectionStart : null;
      const selEnd = activeEl && 'selectionEnd' in activeEl ? activeEl.selectionEnd : null;

      document.getElementById('main-content').innerHTML = renderWorkspaceView(this.state);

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
    if (id === 'filter-tenant-status') { this.state.filters.tenantStatus = e.target.value; this.refreshActiveView(); }
    if (id === 'filter-premise-status') { this.state.filters.premiseStatus = e.target.value; this.refreshActiveView(); }
    if (id === 'filter-contract-status') { this.state.filters.contractStatus = e.target.value; this.refreshActiveView(); }
    if (id === 'filter-doc-type') { this.state.filters.docType = e.target.value; this.refreshActiveView(); }
    if (id === 'filter-only-debtors') { this.state.filters.onlyDebtors = e.target.checked; this.refreshActiveView(); }
    if (id === 'filter-ticket-status') { this.state.filters.ticketStatus = e.target.value; this.refreshActiveView(); }
  }

  async handleContentClick(e) {
    if (e.target.id === 'apply-audit-filter-btn') {
      this.state.filters.auditUser = document.getElementById('filter-audit-user').value.trim();
      this.state.filters.auditAction = document.getElementById('filter-audit-action').value.trim();
      await this.refreshActiveView();
      return;
    }

    const btn = e.target.closest('[data-action]');
    if (!btn) return;
    const action = btn.dataset.action;
    const id = btn.dataset.id ? Number(btn.dataset.id) : null;

    if (action === 'premise-mode') {
      this.state.premiseDisplayMode = btn.dataset.mode;
      document.getElementById('main-content').innerHTML = renderWorkspaceView(this.state);
    } else if (action === 'select-floor') {
      this.state.selectedFloor = Number(btn.dataset.floor);
      document.getElementById('main-content').innerHTML = renderWorkspaceView(this.state);
    } else if (action === 'edit-tenant') {
      const t = this.state.tenants.find(x => x.id === id);
      if (t) this.openTenantModal(t);
    } else if (action === 'edit-premise') {
      const p = this.state.premises.find(x => x.id === id);
      if (p) this.openPremiseModal(p);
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
    } else if (action === 'download-doc') {
      await this.downloadDocument(id);
    } else if (action === 'versions-doc') {
      await this.openVersionsModal(id);
    } else if (action === 'new-version-doc') {
      const doc = this.state.documents.find(x => x.id === id);
      if (doc) await this.openUploadDocumentModal(doc);
    } else if (action === 'record-payment') {
      const cp = this.state.charges.find(x => x.id === id);
      if (cp) this.openPaymentModal(cp);
    } else if (action === 'open-ticket') {
      const tk = this.state.tickets.find(x => x.id === id);
      if (tk) this.openTicketThreadModal(tk);
    } else if (action === 'edit-ticket-status') {
      const tk = this.state.tickets.find(x => x.id === id);
      if (tk) this.openTicketStatusModal(tk);
    } else if (action === 'export-csv') {
      await this.exportCsv(btn.dataset.report);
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
    } else if (action === 'delete-directory') {
      const d = this.state.directories.find(x => x.id === id);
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
    }
  }

  openConfirmModal(title, message, confirmLabel, onConfirm) {
    const body = openModal(title, `
      <div class="form-stack">
        <p style="margin:0;">${escapeHtml(message)}</p>
        <div style="display:flex; justify-content:flex-end; gap:10px; margin-top:8px;">
          <button type="button" id="confirm-cancel-btn" class="btn btn-outline btn-sm">Отмена</button>
          <button type="button" id="confirm-ok-btn" class="btn btn-danger btn-sm">${escapeHtml(confirmLabel)}</button>
        </div>
      </div>
    `);
    body.querySelector('#confirm-cancel-btn').addEventListener('click', closeModal);
    body.querySelector('#confirm-ok-btn').addEventListener('click', async () => {
      closeModal();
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
    if (v === 'users') await this.openCreateUserModal();
    if (v === 'directories') this.openCreateDirectoryModal();
  }

  openTenantModal(tenant) {
    const isEdit = Boolean(tenant);
    const cats = this.state.directories.filter(d => d.dirType === 'BUSINESS_CATEGORY');
    const body = openModal(isEdit ? 'Редактирование арендатора' : 'Новый арендатор', `
      <form id="tenant-form" class="form-stack">
        <div class="field"><label>Наименование организации</label><input name="organizationName" required value="${escapeHtml(tenant?.organizationName || '')}" /></div>
        <div class="form-row-2">
          <div class="field"><label>ИНН</label><input name="inn" required pattern="\\d{10}|\\d{12}" title="10 или 12 цифр" value="${escapeHtml(tenant?.inn || '')}" /></div>
          <div class="field"><label>КПП</label><input name="kpp" pattern="(\\d{9})?" title="9 цифр или пусто" value="${escapeHtml(tenant?.kpp || '')}" /></div>
        </div>
        <div class="field"><label>Контактное лицо</label><input name="contactPerson" required value="${escapeHtml(tenant?.contactPerson || '')}" /></div>
        <div class="form-row-2">
          <div class="field"><label>Телефон</label><input name="phone" required value="${escapeHtml(tenant?.phone || '')}" /></div>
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
        closeModal();
        await this.refreshActiveView();
      } catch (err) {
        showToast(err.message, true);
        this.renderConflictBanner();
      }
    });
  }

  openPremiseModal(premise) {
    const isEdit = Boolean(premise);
    const purposes = this.state.directories.filter(d => d.dirType === 'PREMISE_PURPOSE');
    const body = openModal(isEdit ? `Помещение №${premise.roomNumber}` : 'Новое помещение', `
      <form id="premise-form" class="form-stack">
        <div class="form-row-2">
          <div class="field"><label>Номер помещения</label><input name="roomNumber" required value="${escapeHtml(premise?.roomNumber || '')}" /></div>
          <div class="field"><label>Этаж</label><input name="floor" type="number" min="1" max="50" required value="${premise?.floor ?? 1}" /></div>
        </div>
        <div class="form-row-2">
          <div class="field"><label>Площадь, м²</label><input name="areaSqm" type="number" step="0.1" min="0.1" required value="${premise?.areaSqm ?? ''}" /></div>
          <div class="field"><label>Ставка за м², ₽</label><input name="baseRatePerSqm" type="number" step="0.01" min="0" required value="${premise?.baseRatePerSqm ?? ''}" /></div>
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
      const payload = {
        roomNumber: fd.get('roomNumber'),
        floor: Number(fd.get('floor')),
        areaSqm: area,
        baseRatePerSqm: rate,
        monthlyRate: Math.round(area * rate * 100) / 100,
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
        closeModal();
        await this.refreshActiveView();
      } catch (err) {
        showToast(err.message, true);
        this.renderConflictBanner();
      }
    });
  }

  async openCreateContractModal() {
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
            <div class="field"><label>Дата начала</label><input name="startDate" type="date" required value="2026-12-15" /></div>
            <div class="field"><label>Дата окончания</label><input name="endDate" type="date" required value="2027-12-14" /></div>
          </div>
          <div class="field"><label>Ежемесячная арендная плата, ₽</label><input name="monthlyRent" type="number" step="0.01" min="0.01" required value="${defaultRent}" /></div>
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
        if (endDate < startDate) {
          showToast('Дата окончания не может быть раньше даты начала', true);
          return;
        }
        if (!(monthlyRent > 0)) {
          showToast('Арендная плата должна быть больше нуля', true);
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
          closeModal();
          await this.refreshActiveView();
        } catch (err) {
          showToast(err.message, true);
        }
      });
    } catch (err) {
      showToast(err.message, true);
    }
  }

  openEditContractModal(contract) {
    const body = openModal(`Договор ${contract.contractNumber}`, `
      <form id="contract-edit-form" class="form-stack">
        <div class="form-row-2">
          <div class="field"><label>Дата начала</label><input name="startDate" type="date" required value="${escapeHtml(contract.startDate)}" /></div>
          <div class="field"><label>Дата окончания</label><input name="endDate" type="date" required value="${escapeHtml(contract.endDate)}" /></div>
        </div>
        <div class="field"><label>Арендная плата, ₽</label><input name="monthlyRent" type="number" step="0.01" min="0.01" required value="${contract.monthlyRent}" /></div>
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
      if (endDate < startDate) {
        showToast('Дата окончания не может быть раньше даты начала', true);
        return;
      }
      if (!(monthlyRent > 0)) {
        showToast('Арендная плата должна быть больше нуля', true);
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
        closeModal();
        await this.refreshActiveView();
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
      await this.refreshActiveView();
    } catch (err) {
      showToast(err.message, true);
      this.renderConflictBanner();
    }
  }

  async openUploadDocumentModal(existingDoc) {
    try {
      const isTenant = this.state.user?.role === 'TENANT';
      const docTypes = this.state.directories.filter(d => d.dirType === 'DOCUMENT_TYPE');
      const tenants = isTenant || existingDoc ? [] : await this.api.sendCommand('TENANT_LIST', {});
      const contracts = existingDoc ? [] : await this.api.sendCommand('CONTRACT_LIST', {});

      if (!isTenant && !existingDoc && !tenants.length) {
        showToast('Добавьте хотя бы одного арендатора перед загрузкой документа', true);
        return;
      }

      const body = openModal(existingDoc ? `Новая версия: ${existingDoc.title}` : 'Загрузка документа в хранилище', `
        <form id="doc-upload-form" class="form-stack">
          ${existingDoc ? '' : `
            <div class="field"><label>Название документа</label><input name="title" required placeholder="Договор аренды №..." /></div>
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
          <div class="field"><label>Комментарий к версии</label><input name="comment" value="${existingDoc ? 'Обновлённая редакция' : 'Первичная редакция'}" /></div>
          <div class="field"><label>Файл документа</label><input name="file" type="file" required /></div>
          <div id="upload-progress-wrap" class="hidden">
            <div class="meta-line" id="upload-progress-text" style="margin-bottom:4px;">Передача порциями: 0%</div>
            <div class="progress-track"><div id="upload-progress-bar" class="progress-fill"></div></div>
          </div>
          <button type="submit" class="btn btn-primary">Загрузить порциями на сервер</button>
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
            txt.textContent = `Передача порциями: ${pct}%`;
          });
          showToast(existingDoc ? 'Новая версия документа загружена' : 'Документ сохранён в хранилище');
          closeModal();
          await this.refreshActiveView();
        } catch (err) {
          showToast(err.message, true);
        }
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
    try {
      const versions = await this.api.sendCommand('DOCUMENT_VERSIONS', { documentId: docId });
      const body = openModal('История версий документа', `
        <div class="table-wrap">
          <table>
            <thead><tr><th>Версия</th><th>Файл</th><th>Размер</th><th>Автор</th><th>Дата</th><th></th></tr></thead>
            <tbody>
              ${versions.map(v => `
                <tr>
                  <td class="mono">v${v.versionNumber}</td>
                  <td>${escapeHtml(v.fileName)}<div class="meta-line">${escapeHtml(v.comment || '')}</div></td>
                  <td class="mono">${formatBytes(v.fileSize)}</td>
                  <td>${escapeHtml(v.authorName)}</td>
                  <td class="mono">${formatDate(v.uploadedAt)}</td>
                  <td><button class="btn btn-outline btn-sm" data-ver-dl="${v.versionNumber}">Скачать</button></td>
                </tr>
              `).join('')}
            </tbody>
          </table>
        </div>
      `);
      body.querySelectorAll('[data-ver-dl]').forEach(btn => {
        btn.addEventListener('click', () => this.downloadDocument(docId, Number(btn.dataset.verDl)));
      });
    } catch (err) {
      showToast(err.message, true);
    }
  }

  async openCreateChargeModal() {
    try {
      const contracts = await this.api.sendCommand('CONTRACT_LIST', { status: 'ACTIVE' });
      if (!contracts.length) {
        showToast('Нет действующих договоров для формирования начисления', true);
        return;
      }
      const defaultAmount = contracts[0].monthlyRent;
      const body = openModal('Новое арендное начисление', `
        <form id="charge-form" class="form-stack">
          <div class="field"><label>Договор аренды</label>
            <select name="contractId" required>
              ${contracts.map(c => `<option value="${c.id}" data-rent="${c.monthlyRent}">${escapeHtml(c.contractNumber)} — ${escapeHtml(c.tenantName)} (${c.monthlyRent} ₽)</option>`).join('')}
            </select>
          </div>
          <div class="form-row-2">
            <div class="field"><label>Период (ГГГГ-ММ)</label><input name="period" required pattern="\\d{4}-(0[1-9]|1[0-2])" value="2026-12" /></div>
            <div class="field"><label>Срок оплаты</label><input name="dueDate" type="date" required value="2026-12-25" /></div>
          </div>
          <div class="field"><label>Сумма начисления, ₽</label><input name="chargeAmount" type="number" step="0.01" min="0.01" required value="${defaultAmount}" /></div>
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
        try {
          await this.api.sendCommand('CHARGE_CREATE', {
            contractId: Number(fd.get('contractId')),
            period: fd.get('period'),
            dueDate: fd.get('dueDate'),
            chargeAmount: Number(fd.get('chargeAmount')),
            notes: fd.get('notes')
          });
          showToast('Начисление создано');
          closeModal();
          await this.refreshActiveView();
        } catch (err) {
          showToast(err.message, true);
        }
      });
    } catch (err) {
      showToast(err.message, true);
    }
  }

  openPaymentModal(cp) {
    const body = openModal(`Оплата по счёту ${cp.period}`, `
      <form id="payment-form" class="form-stack">
        <div class="meta-line">Арендатор: <strong>${escapeHtml(cp.tenantName)}</strong> · Остаток долга: <strong>${cp.debtAmount} ₽</strong></div>
        <div class="form-row-2">
          <div class="field"><label>Сумма платежа, ₽</label><input name="paymentAmount" type="number" step="0.01" min="0.01" max="${cp.debtAmount}" required value="${cp.debtAmount}" /></div>
          <div class="field"><label>Дата оплаты</label><input name="paidDate" type="date" required value="${new Date().toISOString().slice(0, 10)}" /></div>
        </div>
        <div class="field"><label>Комментарий</label><input name="notes" placeholder="Платёжное поручение №..." /></div>
        <button type="submit" class="btn btn-primary">Зафиксировать платёж</button>
      </form>
    `);
    body.querySelector('#payment-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      try {
        await this.api.sendCommand('PAYMENT_RECORD', {
          id: cp.id,
          version: cp.version,
          paymentAmount: Number(fd.get('paymentAmount')),
          paidDate: fd.get('paidDate'),
          notes: fd.get('notes')
        });
        showToast('Платёж учтён');
        closeModal();
        await this.refreshActiveView();
      } catch (err) {
        showToast(err.message, true);
        this.renderConflictBanner();
      }
    });
  }

  async openCreateTicketModal() {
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
          <div class="field"><label>Тема</label><input name="subject" required placeholder="Краткая суть обращения" /></div>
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
          closeModal();
          await this.refreshActiveView();
        } catch (err) {
          showToast(err.message, true);
        }
      });
    } catch (err) {
      showToast(err.message, true);
    }
  }

  openTicketThreadModal(tk) {
    const body = openModal(`Обращение #${tk.id}: ${tk.subject}`, `
      <div class="form-stack">
        <div class="meta-line">${escapeHtml(tk.tenantName)} · Статус: ${statusLabel(tk.status).text}</div>
        <p style="margin:0; padding:12px; background:var(--bg-subtle); border-radius:8px;">${escapeHtml(tk.description)}</p>
        <div style="display:flex; flex-direction:column; gap:8px; max-height:240px; overflow-y:auto;">
          ${(tk.comments || []).map(c => `
            <div style="border:1px solid var(--border-hairline); border-radius:8px; padding:10px;">
              <div class="meta-line"><strong>${escapeHtml(c.authorName)}</strong> · ${escapeHtml(roleTitle(c.authorRole))}</div>
              <div style="margin-top:4px;">${escapeHtml(c.message)}</div>
            </div>
          `).join('')}
        </div>
        <form id="comment-form" class="form-stack">
          <div class="field"><label>Новый комментарий</label><textarea name="message" rows="2" required></textarea></div>
          <button type="submit" class="btn btn-primary btn-sm">Отправить комментарий</button>
        </form>
      </div>
    `);
    body.querySelector('#comment-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const message = new FormData(e.target).get('message');
      try {
        await this.api.sendCommand('TICKET_COMMENT_ADD', { ticketId: tk.id, message });
        showToast('Комментарий добавлен');
        closeModal();
        await this.refreshActiveView();
      } catch (err) {
        showToast(err.message, true);
      }
    });
  }

  openTicketStatusModal(tk) {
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
        closeModal();
        await this.refreshActiveView();
      } catch (err) {
        showToast(err.message, true);
        this.renderConflictBanner();
      }
    });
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

  async openCreateUserModal() {
    try {
      const tenants = await this.api.sendCommand('TENANT_LIST', {});
      const body = openModal('Создание учётной записи', `
        <form id="user-form" class="form-stack">
          <div class="form-row-2">
            <div class="field"><label>Логин</label><input name="login" required /></div>
            <div class="field"><label>Пароль</label><input name="password" type="password" required /></div>
          </div>
          <div class="field"><label>ФИО</label><input name="fullName" required /></div>
          <div class="form-row-2">
            <div class="field"><label>Роль</label>
              <select name="role">
                <option value="STAFF">Сотрудник ТРЦ</option>
                <option value="TENANT">Арендатор</option>
                <option value="ADMIN">Администратор</option>
              </select>
            </div>
            <div class="field"><label>Привязка к арендатору</label>
              <select name="tenantId">
                <option value="">Не привязан</option>
                ${tenants.map(t => `<option value="${t.id}">${escapeHtml(t.organizationName)}</option>`).join('')}
              </select>
            </div>
          </div>
          <button type="submit" class="btn btn-primary">Создать учётную запись</button>
        </form>
      `);
      body.querySelector('#user-form').addEventListener('submit', async (e) => {
        e.preventDefault();
        const fd = new FormData(e.target);
        const role = fd.get('role');
        const tenantIdVal = fd.get('tenantId');
        if (role === 'TENANT' && !tenantIdVal) {
          showToast('Для роли «Арендатор» выберите организацию', true);
          return;
        }
        try {
          await this.api.sendCommand('USER_CREATE', {
            login: fd.get('login'),
            password: fd.get('password'),
            fullName: fd.get('fullName'),
            role,
            tenantId: role === 'TENANT' && tenantIdVal ? Number(tenantIdVal) : null
          });
          showToast('Пользователь создан');
          closeModal();
          await this.refreshActiveView();
        } catch (err) {
          showToast(err.message, true);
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
      await this.refreshActiveView();
    } catch (err) {
      showToast(err.message, true);
      this.renderConflictBanner();
    }
  }

  async deleteUser(id) {
    try {
      await this.api.sendCommand('USER_DELETE', { id });
      showToast('Пользователь удалён');
      await this.refreshActiveView();
    } catch (err) {
      showToast(err.message, true);
    }
  }

  openCreateDirectoryModal() {
    const body = openModal('Новая запись справочника', `
      <form id="dir-form" class="form-stack">
        <div class="field"><label>Тип справочника</label>
          <select name="dirType">
            <option value="DOCUMENT_TYPE">Тип документа</option>
            <option value="PREMISE_PURPOSE">Назначение помещения</option>
            <option value="BUSINESS_CATEGORY">Категория арендатора</option>
          </select>
        </div>
        <div class="form-row-2">
          <div class="field"><label>Код</label><input name="code" required placeholder="CUSTOM_CODE" /></div>
          <div class="field"><label>Наименование</label><input name="name" required /></div>
        </div>
        <div class="field"><label>Описание</label><input name="description" /></div>
        <button type="submit" class="btn btn-primary">Добавить</button>
      </form>
    `);
    body.querySelector('#dir-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      try {
        await this.api.sendCommand('DIRECTORY_CREATE', Object.fromEntries(fd.entries()));
        showToast('Запись добавлена');
        closeModal();
        await this.refreshActiveView();
      } catch (err) {
        showToast(err.message, true);
      }
    });
  }

  async deleteDirectory(id) {
    try {
      await this.api.sendCommand('DIRECTORY_DELETE', { id });
      showToast('Запись справочника удалена');
      await this.refreshActiveView();
    } catch (err) {
      showToast(err.message, true);
    }
  }

  async createBackup() {
    try {
      const res = await this.api.sendCommand('BACKUP_CREATE');
      triggerTextDownload(res.fileName, res.backupJson, 'application/json;charset=utf-8');
      showToast('Резервная копия создана и скачана');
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
          await this.refreshActiveView();
        } catch (err) {
          showToast(err.message, true);
        }
      }
    );
  }

  openNotificationsModal() {
    const items = this.state.notifications || [];
    const body = openModal('Уведомления', items.length === 0
      ? '<div class="empty-state">Уведомлений пока нет.</div>'
      : `<div style="display:flex; flex-direction:column; gap:10px;">
          ${items.map(n => `
            <div style="border:1px solid var(--border-hairline); border-radius:8px; padding:12px; opacity:${n.read ? '0.65' : '1'};">
              <div style="display:flex; justify-content:space-between; gap:10px;">
                <strong>${escapeHtml(n.title)}</strong>
                ${n.read ? '<span class="meta-line">Прочитано</span>' : `<button class="btn btn-outline btn-sm" data-read-notif="${n.id}">Прочитать</button>`}
              </div>
              <div class="meta-line" style="margin-top:4px;">${escapeHtml(n.message)}</div>
            </div>
          `).join('')}
        </div>`);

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