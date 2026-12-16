import { ApiClient } from './models/ApiClient.js';
import { AppState } from './models/AppState.js';
import { AppController } from './controllers/AppController.js';

/**
 * Точка входа клиентского приложения (HTML/CSS/JS, архитектура MVC).
 */
window.addEventListener('DOMContentLoaded', () => {
  const state = new AppState();
  const api = new ApiClient(state);
  const controller = new AppController(state, api);
  controller.init();
});
