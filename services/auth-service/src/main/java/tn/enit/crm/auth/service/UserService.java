package tn.enit.crm.auth.service;

import java.time.Instant;
import java.util.List;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tn.enit.crm.auth.domain.Role;
import tn.enit.crm.auth.domain.User;
import tn.enit.crm.auth.dto.AuthDtos.CreateUserRequest;
import tn.enit.crm.auth.dto.AuthDtos.UserResponse;
import tn.enit.crm.auth.events.EventPublisher;
import tn.enit.crm.auth.repository.UserRepository;
import tn.enit.crm.auth.web.ConflictException;
import tn.enit.crm.auth.web.NotFoundException;

/** Gestion des comptes. Toute création publie {@code crm.auth.user-created} via l'outbox. */
@Service
public class UserService {

    public static final String TOPIC_USER_CREATED = "crm.auth.user-created";

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final EventPublisher events;

    public UserService(UserRepository users, PasswordEncoder passwordEncoder, EventPublisher events) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.events = events;
    }

    @Transactional
    public UserResponse create(CreateUserRequest request) {
        String email = request.email().trim().toLowerCase();
        if (users.existsByEmailIgnoreCase(email)) {
            throw new ConflictException("Un compte existe déjà pour cet e-mail");
        }
        User user = users.save(new User(email, request.fullName().trim(),
                passwordEncoder.encode(request.password()), request.role()));
        events.publish(TOPIC_USER_CREATED, "user/" + user.getId(), new UserCreated(
                user.getId(), user.getFullName(), user.getEmail(), user.getRole().name(), user.getCreatedAt()));
        return UserResponse.from(user);
    }

    @Transactional(readOnly = true)
    public List<UserResponse> list() {
        return users.findAll().stream().map(UserResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public List<UserResponse> listByRole(Role role) {
        return users.findByRoleOrderByIdAsc(role).stream().map(UserResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public UserResponse get(Long id) {
        return users.findById(id).map(UserResponse::from)
                .orElseThrow(() -> new NotFoundException("Utilisateur " + id + " introuvable"));
    }

    @Transactional
    public UserResponse setActive(Long id, boolean active) {
        User user = users.findById(id).orElseThrow(() -> new NotFoundException("Utilisateur " + id + " introuvable"));
        user.setActive(active);
        return UserResponse.from(user);
    }

    /** Charge utile de l'événement {@code crm.auth.user-created} (voir docs/evenements.md). */
    public record UserCreated(Long userId, String fullName, String email, String role, Instant createdAt) { }
}
