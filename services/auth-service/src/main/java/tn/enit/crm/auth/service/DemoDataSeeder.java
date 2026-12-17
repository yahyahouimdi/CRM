package tn.enit.crm.auth.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tn.enit.crm.auth.config.CrmProperties;
import tn.enit.crm.auth.domain.Role;
import tn.enit.crm.auth.dto.AuthDtos.CreateUserRequest;
import tn.enit.crm.auth.repository.UserRepository;

/**
 * Données de démonstration : crée les comptes au premier démarrage (base vide).
 * Les mots de passe viennent de l'environnement (.env / Secret), jamais du dépôt.
 * Les comptes passent par {@link UserService} : ils publient donc {@code user-created}
 * et les autres services (analytics, notification) en reçoivent une copie.
 * Ordre de création fixe : ids 1 (admin), 2 (manager), 3 et 4 (commerciaux), repris
 * par les seeds des autres services.
 */
@Component
@ConditionalOnProperty(name = "crm.seed.enabled", havingValue = "true")
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(DemoDataSeeder.class);

    private final UserRepository users;
    private final UserService userService;
    private final CrmProperties.Seed seed;

    public DemoDataSeeder(UserRepository users, UserService userService, CrmProperties props) {
        this.users = users;
        this.userService = userService;
        this.seed = props.seed();
    }

    @Override
    public void run(ApplicationArguments args) {
        if (users.count() > 0) {
            return;
        }
        if (isBlank(seed.adminPassword()) || isBlank(seed.demoPassword())) {
            LOG.warn("Seed ignoré : CRM_ADMIN_PASSWORD ou CRM_DEMO_PASSWORD non défini");
            return;
        }
        userService.create(new CreateUserRequest(seed.adminEmail(), "Administrateur CRM", seed.adminPassword(), Role.ADMIN));
        userService.create(new CreateUserRequest("manager@crm.local", "Mariem Ben Salah", seed.demoPassword(), Role.MANAGER));
        userService.create(new CreateUserRequest("commercial1@crm.local", "Youssef Trabelsi", seed.demoPassword(), Role.COMMERCIAL));
        userService.create(new CreateUserRequest("commercial2@crm.local", "Sarra Gharbi", seed.demoPassword(), Role.COMMERCIAL));
        LOG.info("Comptes de démonstration créés (4)");
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
