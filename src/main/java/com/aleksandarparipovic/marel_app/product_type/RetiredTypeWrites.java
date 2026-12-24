package com.aleksandarparipovic.marel_app.product_type;

import com.aleksandarparipovic.marel_app.common.ConflictException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Types are retired (V114): what they held is the product's own. Their pages may
 * still be open in a tab loaded before the change, so reading keeps answering and
 * every write gets one plain answer. Goes away together with the type tables.
 */
@Configuration
public class RetiredTypeWrites implements WebMvcConfigurer, HandlerInterceptor {

    public static final String MESSAGE = "Tipovi proizvoda su ukinuti. Osvežite aplikaciju pa pokušajte ponovo.";

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns(
                "/api/product-types/**",
                "/api/product-type-attributes/**",
                "/api/product-type-operations/**",
                // The values of a type's fields; a product's lines are its custom-attributes.
                "/api/products/*/attributes");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (HttpMethod.GET.matches(request.getMethod()) || HttpMethod.OPTIONS.matches(request.getMethod())
                || HttpMethod.HEAD.matches(request.getMethod())) {
            return true;
        }
        throw new ConflictException(MESSAGE);
    }
}
