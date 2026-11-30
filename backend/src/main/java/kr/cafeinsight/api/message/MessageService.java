package kr.cafeinsight.api.message;

import java.util.List;
import java.util.Map;

import kr.cafeinsight.api.auth.AuthRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MessageService {
    private final MessageRepository messages;

    public MessageService(MessageRepository messages) { this.messages = messages; }

    public Map<String, Object> stores(AuthRepository.Account actor) {
        return Map.of("stores", messages.stores("STAFF".equals(actor.role()) ? actor.storeId() : null, actor.role()));
    }

    public Map<String, Object> conversation(AuthRepository.Account actor, long storeId) {
        checkStore(actor, storeId);
        messages.markRead(storeId, actor.role());
        List<Map<String, Object>> items = messages.messages(storeId);
        return Map.of("messages", items);
    }

    public Map<String, Object> send(AuthRepository.Account actor, long storeId, String kind, String body) {
        checkStore(actor, storeId);
        String text = body == null ? "" : body.trim();
        if (text.isEmpty() || text.length() > 2000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "메시지를 1~2000자로 입력하세요.");
        }
        String messageKind = "STAFF".equals(actor.role()) && "SUGGESTION".equals(kind) ? "SUGGESTION" : "CHAT";
        messages.save(storeId, actor.email(), actor.role(), messageKind, text);
        return conversation(actor, storeId);
    }

    private void checkStore(AuthRepository.Account actor, long storeId) {
        if ("STAFF".equals(actor.role()) && !Long.valueOf(storeId).equals(actor.storeId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "다른 매장의 메시지는 볼 수 없습니다.");
        }
        if (!messages.storeExists(storeId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "매장을 찾을 수 없습니다.");
        }
    }
}
