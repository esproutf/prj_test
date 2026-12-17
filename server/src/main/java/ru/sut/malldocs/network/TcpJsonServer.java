package ru.sut.malldocs.network;

import ru.sut.malldocs.config.ServerConfig;
import ru.sut.malldocs.controller.CommandRouter;
import ru.sut.malldocs.util.ServerEventListener;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Многопоточный TCP-сервер на основе java.net.ServerSocket и пула потоков ExecutorService.
 */
public class TcpJsonServer {
    private final ServerConfig config;
    private final CommandRouter router;
    private final ServerEventListener listener;
    private final ExecutorService executor;
    private final int maxBodyBytes;
    private volatile boolean running;
    private volatile ServerSocket serverSocket;
    private volatile int actualPort = -1;

    public TcpJsonServer(ServerConfig config, CommandRouter router) {
        this(config, router, ServerEventListener.NOOP);
    }

    public TcpJsonServer(ServerConfig config, CommandRouter router, ServerEventListener listener) {
        this.config = config;
        this.router = router;
        this.listener = listener != null ? listener : ServerEventListener.NOOP;
        this.executor = Executors.newFixedThreadPool(config.getThreadPoolSize());
        long cap = Math.max(config.getMaxUploadBytes() * 2L, 32L * 1024L * 1024L);
        this.maxBodyBytes = (int) Math.min(cap, 64L * 1024L * 1024L);
    }

    public void start() throws IOException {
        InetAddress bindAddress = InetAddress.getByName(config.getHost());
        try (ServerSocket socket = new ServerSocket(config.getPort(), 50, bindAddress)) {
            this.serverSocket = socket;
            this.actualPort = socket.getLocalPort();
            running = true;
            listener.onInfo("TcpJsonServer", "Сервер ТРЦ запущен на " + config.getHost() + ":" + actualPort);
            listener.onInfo("TcpJsonServer", "Каталог веб-клиента: " + config.getFrontendDir());
            listener.onInfo("TcpJsonServer", "Пул потоков: " + config.getThreadPoolSize() + " обработчиков");

            while (running) {
                try {
                    Socket clientSocket = socket.accept();
                    executor.submit(new ClientHandler(clientSocket, router, config.getFrontendDir(), maxBodyBytes, listener));
                } catch (SocketException ex) {
                    if (!running) {
                        break;
                    }
                    throw ex;
                }
            }
        } finally {
            stop();
        }
    }

    public int getActualPort() {
        return actualPort;
    }

    public boolean isRunning() {
        return running;
    }

    public void stop() {
        running = false;
        ServerSocket ss = this.serverSocket;
        if (ss != null && !ss.isClosed()) {
            try {
                ss.close();
            } catch (IOException ignored) {
            }
        }
        executor.shutdown();
    }
}