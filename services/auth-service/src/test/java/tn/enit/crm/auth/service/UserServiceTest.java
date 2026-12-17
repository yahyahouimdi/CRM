package tn.enit.crm.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import tn.enit.crm.auth.domain.Role;
import tn.enit.crm.auth.domain.User;
import tn.enit.crm.auth.dto.AuthDtos.CreateUserRequest;
import tn.enit.crm.auth.events.EventPublisher;
import tn.enit.crm.auth.repository.UserRepository;
import tn.enit.crm.auth.web.ConflictException;
import tn.enit.crm.auth.web.NotFoundException;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock UserRepository users;
    @Mock PasswordEncoder passwordEncoder;
    @Mock EventPublisher events;
    @InjectMocks UserService service;

    static User user(long id, String email, Role role) {
        User u = new User(email, "Nom " + id, "hash", role);
        ReflectionTestUtils.setField(u, "id", id);
        return u;
    }

    @Test
    void createHashesPasswordNormalizesEmailAndPublishesEvent() {
        when(users.existsByEmailIgnoreCase("ali@crm.local")).thenReturn(false);
        when(passwordEncoder.encode("motdepasse")).thenReturn("bcrypt-hash");
        when(users.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            ReflectionTestUtils.setField(u, "id", 7L);
            return u;
        });

        var created = service.create(new CreateUserRequest(" Ali@CRM.local ", "Ali", "motdepasse", Role.COMMERCIAL));

        assertThat(created.id()).isEqualTo(7L);
        assertThat(created.email()).isEqualTo("ali@crm.local");
        verify(events).publish(eq(UserService.TOPIC_USER_CREATED), eq("user/7"), any(UserService.UserCreated.class));
    }

    @Test
    void createRejectsDuplicateEmail() {
        when(users.existsByEmailIgnoreCase("ali@crm.local")).thenReturn(true);

        assertThatThrownBy(() -> service.create(new CreateUserRequest("ali@crm.local", "Ali", "motdepasse", Role.ADMIN)))
                .isInstanceOf(ConflictException.class);
        verify(events, never()).publish(any(), any(), any());
    }

    @Test
    void getThrowsWhenMissing() {
        when(users.findById(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.get(99L)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void listAndListByRoleMapToDtos() {
        when(users.findAll()).thenReturn(List.of(user(1, "a@x.tn", Role.ADMIN)));
        when(users.findByRoleOrderByIdAsc(Role.COMMERCIAL)).thenReturn(List.of(user(3, "c@x.tn", Role.COMMERCIAL)));

        assertThat(service.list()).extracting("email").containsExactly("a@x.tn");
        assertThat(service.listByRole(Role.COMMERCIAL)).extracting("id").containsExactly(3L);
    }

    @Test
    void setActiveTogglesFlag() {
        User u = user(2, "m@x.tn", Role.MANAGER);
        when(users.findById(2L)).thenReturn(Optional.of(u));

        assertThat(service.setActive(2L, false).active()).isFalse();
    }
}
