package com.narvalo.photoservice.processing;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Slf4j
@Configuration
@EnableScheduling
@EnableConfigurationProperties(ProcessingProperties.class)
public class ProcessingConfig {

    /** libvips when installed (the Docker image), otherwise the Java fallback (JPEG/PNG/GIF only). */
    @Bean
    public ImageResizer imageResizer() {
        ImageResizer resizer = VipsImageResizer.available() ? new VipsImageResizer() : new JavaImageResizer();
        log.info("Image processing with {}", resizer.name());
        return resizer;
    }

    @Bean
    public VideoTools videoTools(ProcessingProperties properties) {
        return new VideoTools(properties.ffmpeg(), properties.ffprobe());
    }
}
