package com.elmacore.agentplatform.tool.application;

import com.elmacore.agentplatform.tool.domain.ToolFailure;
import java.util.concurrent.Semaphore;
import java.util.function.*;

/** Nonblocking process admission; fixed local handlers retain JDBC transaction/statement deadlines. */
public final class ToolCallLimits {
    private final Semaphore slots;
    private final LongSupplier nanoTime;
    public ToolCallLimits() {this(4,System::nanoTime);}
    public ToolCallLimits(int concurrency,LongSupplier nanoTime) {
        if(concurrency<1 || concurrency>4) throw new IllegalArgumentException("Invalid tool concurrency");
        slots=new Semaphore(concurrency);this.nanoTime=nanoTime;
    }
    public <T>T execute(int timeoutMs,boolean readOnly,Runnable authorize,Supplier<T> handler) {
        if(!slots.tryAcquire()) throw new ToolFailure("tool_busy",503);
        long started=nanoTime.getAsLong();
        try {
            authorize.run();check(started,timeoutMs);
            T result=handler.get();
            // Never mislabel a committed action as timed out. Its SQL deadline and durable state are authoritative.
            if(readOnly) check(started,timeoutMs);
            return result;
        } finally {slots.release();}
    }
    private void check(long started,int timeoutMs) {
        if(Thread.currentThread().isInterrupted()) throw new ToolFailure("tool_cancelled",409);
        if(nanoTime.getAsLong()-started>timeoutMs*1_000_000L) throw new ToolFailure("tool_timeout",504);
    }
}
