package dev.javaagent.service;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** One upstream call. Completion and cancellation compete for the same terminal state. */
public final class Generation {
    private final CompletableFuture<String> result = new CompletableFuture<>();
    private final StringBuilder partial = new StringBuilder();
    private HttpURLConnection connection;

    public synchronized void attach(HttpURLConnection current) {
        if (result.isDone()) throw new CancellationException();
        connection = current;
    }

    synchronized void append(String chunk, Consumer<String> output) {
        if (result.isDone()) throw new CancellationException();
        partial.append(chunk);
        output.accept(chunk);
    }

    public boolean stop() {
        HttpURLConnection current;
        synchronized (this) {
            if (!result.cancel(false)) return false;
            current = connection;
            connection = null;
        }
        // Unblock the response writer before closing a potentially stalled upstream socket.
        if (current != null) current.disconnect();
        return true;
    }

    synchronized String partialText() {
        return partial.toString();
    }

    String run(Executor executor, Callable<String> call) throws IOException {
        executor.execute(() -> {
            try {
                if (!result.isDone()) result.complete(call.call());
            } catch (Exception error) {
                result.completeExceptionally(error);
            }
        });
        try {
            return result.join();
        } catch (CompletionException error) {
            if (error.getCause() instanceof IOException) throw (IOException) error.getCause();
            throw new IOException("模型生成异常。", error);
        }
    }
}
