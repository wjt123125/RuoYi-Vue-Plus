package org.dromara.databus.open;

/**
 * 开放接口调用上下文持有者（请求线程内传递）。
 *
 * @author databus
 */
public final class DatabusOpenContextHolder {

    private static final ThreadLocal<DatabusOpenContext> HOLDER = new ThreadLocal<>();

    private DatabusOpenContextHolder() {
    }

    public static void set(DatabusOpenContext context) {
        HOLDER.set(context);
    }

    public static DatabusOpenContext get() {
        return HOLDER.get();
    }

    /**
     * 取上下文，缺失时按未鉴权处理。
     */
    public static DatabusOpenContext require() {
        DatabusOpenContext context = HOLDER.get();
        if (context == null) {
            throw new OpenApiException(401, "缺少开放接口鉴权上下文");
        }
        return context;
    }

    public static void clear() {
        HOLDER.remove();
    }

}