package com.dnu.sfm.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.i18n.CookieLocaleResolver;
import org.springframework.web.servlet.i18n.LocaleChangeInterceptor;

import java.time.Duration;
import java.util.Locale;

/**
 * Internationalization support (English / Ukrainian).
 * <p>
 * The active language is stored in a browser cookie ("app_locale") and can be
 * switched from the language menu in the navbar or by appending the
 * {@code ?lang=uk} / {@code ?lang=en} request parameter to any URL.
 * The {@link LocaleChangeInterceptor} applies the parameter on every request
 * and persists the choice through the {@link CookieLocaleResolver}.
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    /** Name of the request parameter used to switch the language (e.g. ?lang=uk). */
    public static final String LANG_PARAMETER = "lang";

    /** Cookie that remembers the user's language between visits. */
    public static final String LOCALE_COOKIE_NAME = "app_locale";

    // using Duration instead of deprecated setCookieMaxAge
    @Bean
    public LocaleResolver localeResolver() {
        CookieLocaleResolver resolver = new CookieLocaleResolver(LOCALE_COOKIE_NAME);
        // The site is English by default; Ukrainian is one click away.
        resolver.setDefaultLocale(Locale.ENGLISH);
        // Keep the chosen language for a year.
        resolver.setCookieMaxAge(Duration.ofDays(365));
        resolver.setCookiePath("/");
        return resolver;
    }

    @Bean
    public LocaleChangeInterceptor localeChangeInterceptor() {
        LocaleChangeInterceptor interceptor = new LocaleChangeInterceptor();
        interceptor.setParamName(LANG_PARAMETER);
        return interceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(localeChangeInterceptor());
    }
}
