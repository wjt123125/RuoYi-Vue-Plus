package org.dromara.databus.open;

import org.dromara.common.core.domain.R;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 开放接口异常处理：把 {@link OpenApiException} 的状态码落到 HTTP 响应。
 * <p>
 * 过滤器内的鉴权异常已单独处理；进入控制器后抛出的异常由本处理器接管，
 * 保证外部调用方看到真实的 403/404/429 状态，而不是统一 200。
 *
 * @author databus
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class DatabusOpenExceptionHandler {

    @ExceptionHandler(OpenApiException.class)
    public ResponseEntity<R<Void>> handle(OpenApiException e) {
        return ResponseEntity.status(e.getStatus()).body(R.fail(e.getStatus(), e.getMessage()));
    }

}