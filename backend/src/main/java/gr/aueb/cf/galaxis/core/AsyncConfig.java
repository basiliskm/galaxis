package gr.aueb.cf.galaxis.core;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

// Scheduling: το heartbeat των ζωντανών ειδοποιήσεων (ChatEvents).
@Configuration
@EnableAsync
@EnableScheduling
public class AsyncConfig {
}
