package dev.streamsreflowing.core.plate;

/** 请求来源跟随实际执行的建板函数，线程池、优先级和队列标记都不能代表来源。 */
public enum PlateSource {
    STARTUP(Kind.STARTUP),
    CHUNK_STEP(Kind.DEMAND),
    STRUCTURE(Kind.DEMAND),
    FLOW_GRID(Kind.DEMAND),
    PLAN_API(Kind.DEMAND),
    DIRECT(Kind.DEMAND),
    RUNTIME(Kind.PREFETCH),
    PLAYER_VIEW(Kind.PREFETCH),
    LOOKAHEAD(Kind.PREFETCH),
    PORTAL(Kind.PREFETCH),
    NEIGHBOR(Kind.PREFETCH),
    TELEPORT(Kind.PREFETCH),
    ORIGIN(Kind.PREFETCH),
    TIMEOUT_FALLBACK(Kind.FALLBACK);

    public enum Kind { STARTUP, DEMAND, PREFETCH, FALLBACK }
    /** 表示本次调用取得有效河网的方式，等待其他建板者也算共享。 */
    public enum Result { BUILT, RESTORED, SHARED }

    private final Kind kind;

    PlateSource(Kind kind) { this.kind = kind; }
    public Kind kind() { return kind; }
}
