package kr.cafeinsight.api.notification;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {
    private final NotificationService notifications;

    public NotificationController(NotificationService notifications) {
        this.notifications = notifications;
    }

    @GetMapping
    public Map<String, Object> list() {
        return notifications.list();
    }

    @PatchMapping("/{id}/read")
    public Map<String, Object> markRead(@PathVariable long id) {
        notifications.markRead(id);
        return notifications.list();
    }

    @PostMapping("/read-all")
    public Map<String, Object> markAllRead() {
        notifications.markAllRead();
        return notifications.list();
    }
}
