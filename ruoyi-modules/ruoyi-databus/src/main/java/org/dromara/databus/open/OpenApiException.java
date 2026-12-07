package org.dromara.databus.open;

/**
 * 开放接口异常：携带 HTTP 状态码，过滤器统一转成 R.fail。
 *
 * @author databus
 */
public class OpenApiException extends RuntimeException {

    private final int status;

    public OpenApiException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int getStatus() {
        return status;
    }

}