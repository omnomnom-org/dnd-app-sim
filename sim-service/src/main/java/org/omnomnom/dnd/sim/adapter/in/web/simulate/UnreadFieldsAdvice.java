package org.omnomnom.dnd.sim.adapter.in.web.simulate;

import java.lang.reflect.Type;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

/**
 * Refuses a body's unread fields as soon as it is read, before its values are validated: an answer that only named what
 * else is wrong would leave its sender to think the field was heeded.
 */
@ControllerAdvice
final class UnreadFieldsAdvice extends RequestBodyAdviceAdapter {

    @Override
    public boolean supports(MethodParameter parameter, Type targetType, Class<? extends HttpMessageConverter<?>> converterType) {
        return SimulateRequests.RefusesUnread.class.isAssignableFrom(parameter.getParameterType());
    }

    @Override
    public Object afterBodyRead(Object body, HttpInputMessage inputMessage, MethodParameter parameter, Type targetType,
            Class<? extends HttpMessageConverter<?>> converterType) {
        if (body instanceof SimulateRequests.RefusesUnread read) {
            read.refuseUnread();
        }
        return body;
    }
}
