package com.ticketflow.web;

import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/** Builds the {@link Caller} from the gateway's headers (anonymous when absent or malformed). */
public class CallerArgumentResolver implements HandlerMethodArgumentResolver {

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return Caller.class.equals(parameter.getParameterType());
    }

    @Override
    public Caller resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                  NativeWebRequest request, WebDataBinderFactory binderFactory) {
        return resolve(request.getHeader(Caller.USER_ID_HEADER), request.getHeader(Caller.CUSTOMER_ID_HEADER),
                request.getHeader(Caller.ROLES_HEADER));
    }

    static Caller resolve(String userId, String customerId, String roles) {
        if (userId == null || userId.isBlank()) {
            return Caller.anonymous();
        }
        Long id = null;
        if (customerId != null && !customerId.isBlank()) {
            try {
                id = Long.valueOf(customerId.trim());
            } catch (NumberFormatException e) {
                return Caller.anonymous();
            }
        }
        return new Caller(userId.trim(), id, Caller.parseRoles(roles));
    }
}
