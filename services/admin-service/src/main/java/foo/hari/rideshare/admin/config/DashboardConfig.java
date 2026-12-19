package foo.hari.rideshare.admin.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Serves the dashboard in static/admin at /admin/. The page is public; the data behind it is not. */
@Configuration
public class DashboardConfig implements WebMvcConfigurer {

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addRedirectViewController("/admin", "/admin/"); // so that relative links resolve
        registry.addViewController("/admin/").setViewName("forward:/admin/index.html");
    }
}
