package dev.javaagent.config;

import com.google.gson.Gson;
import dev.javaagent.common.JsonSupport;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.servlet.config.annotation.AsyncSupportConfigurer;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {
    @Autowired
    private ApiInterceptor apiInterceptor;

    @Bean
    public Gson gson() {
        return JsonSupport.GSON;
    }

    @Bean
    public ThreadPoolTaskExecutor chatExecutor() {
        return streamExecutor("chat-stream-", 8);
    }

    @Bean
    public ThreadPoolTaskExecutor modelExecutor() {
        // Leave capacity for a new question while cancelled sockets are closing.
        return streamExecutor("model-call-", 16);
    }

    private ThreadPoolTaskExecutor streamExecutor(String prefix, int limit) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(limit);
        executor.setQueueCapacity(0);
        executor.setThreadNamePrefix(prefix);
        executor.setTaskDecorator(task -> {
            String traceId = MDC.get("traceId");
            return () -> {
                if (traceId == null) {
                    task.run();
                    return;
                }
                try (MDC.MDCCloseable ignored = MDC.putCloseable("traceId", traceId)) {
                    task.run();
                }
            };
        });
        return executor;
    }

    @Override
    public void configureAsyncSupport(AsyncSupportConfigurer configurer) {
        configurer.setTaskExecutor(chatExecutor());
        // Model clients bound read inactivity. A total MVC timeout would cut off active responses.
        configurer.setDefaultTimeout(0);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(apiInterceptor).addPathPatterns("/api/**");
    }
}
