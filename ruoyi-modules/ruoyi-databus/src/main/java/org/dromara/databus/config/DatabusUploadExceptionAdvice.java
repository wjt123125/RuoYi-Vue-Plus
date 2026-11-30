package org.dromara.databus.config;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.domain.R;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * 上传超限异常处理。
 * <p>
 * 放在业务模块而不是 ruoyi-common-web：框架的全局异常处理器升级时会被覆盖，
 * 这里单独兜住，优先级高于框架的 RuntimeException 分支，避免只返回错误编号。
 *
 * @author databus
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class DatabusUploadExceptionAdvice {

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public R<Void> handleMaxUploadSizeExceeded(MaxUploadSizeExceededException e, HttpServletRequest request) {
        log.error("请求地址'{}',上传文件超过大小限制: {}", request.getRequestURI(), e.getMessage());
        return R.fail("上传文件超过大小限制");
    }
}