package com.ashutosh.auth_service.authentication.repository;

import com.ashutosh.auth_service.authentication.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class UserRepositoryTest {

    @Autowired
    private UserRepository userRepository;

    @Test
    void testCaseInsensitiveLookupAndActiveUserSearch() {
        User activeAlice = new User();
        activeAlice.setName("Alice Johnson");
        activeAlice.setEmail("alice@chatapp.local");
        activeAlice.setPasswordHash("hash1");
        activeAlice.setRole("ROLE_USER");
        activeAlice.setIsActive(true);
        activeAlice = userRepository.save(activeAlice);

        User inactiveBob = new User();
        inactiveBob.setName("Bob Inactive");
        inactiveBob.setEmail("bob@chatapp.local");
        inactiveBob.setPasswordHash("hash2");
        inactiveBob.setRole("ROLE_USER");
        inactiveBob.setIsActive(false);
        userRepository.save(inactiveBob);

        Optional<UUID> foundId = userRepository.findIdByEmail("ALICE@CHATAPP.LOCAL");
        assertTrue(foundId.isPresent());
        assertEquals(activeAlice.getId(), foundId.get());

        assertTrue(userRepository.findByEmailIgnoreCaseAndIsActiveTrue("ALICE@chatapp.local").isPresent());
        assertTrue(userRepository.findByEmailIgnoreCaseAndIsActiveTrue("bob@chatapp.local").isEmpty());

        List<User> searchResults = userRepository.searchActiveUsers("aLiCe", PageRequest.of(0, 20));
        assertEquals(1, searchResults.size());
        assertEquals(activeAlice.getId(), searchResults.get(0).getId());

        List<User> bobSearch = userRepository.searchActiveUsers("bob", PageRequest.of(0, 20));
        assertTrue(bobSearch.isEmpty());
    }
}
