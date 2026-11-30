package kr.cafeinsight.api.message;

import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import kr.cafeinsight.api.auth.AuthRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/messages")
public class MessageController {
    private final MessageService messages;

    public MessageController(MessageService messages) { this.messages = messages; }

    @GetMapping
    public Map<String, Object> stores(HttpServletRequest request) {
        return messages.stores(actor(request));
    }

    @GetMapping("/{storeId}")
    public Map<String, Object> conversation(@PathVariable long storeId, HttpServletRequest request) {
        return messages.conversation(actor(request), storeId);
    }

    @PostMapping
    public Map<String, Object> send(@RequestBody SendMessageRequest body, HttpServletRequest request) {
        return messages.send(actor(request), body.storeId(), body.kind(), body.body());
    }

    private static AuthRepository.Account actor(HttpServletRequest request) {
        return (AuthRepository.Account) request.getAttribute("cafeActor");
    }

    public record SendMessageRequest(long storeId, String kind, String body) {}
}
