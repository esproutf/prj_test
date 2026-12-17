package ru.sut.malldocs.util;

/**
 * Интерфейс слушателя событий сервера.
 * Позволяет слоям Model, Network и Controller сообщать о событиях без прямого вывода в консоль
 * и без зависимости от пакета view.
 */
public interface ServerEventListener {
    ServerEventListener NOOP = new ServerEventListener() {};

    default void onInfo(String component, String message) {
    }

    default void onWarn(String component, String message) {
    }

    default void onError(String component, String message, Throwable throwable) {
    }
}