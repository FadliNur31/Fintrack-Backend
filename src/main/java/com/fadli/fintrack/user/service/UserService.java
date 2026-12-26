package com.fadli.fintrack.user.service;

import com.fadli.fintrack.user.entity.User;
import com.fadli.fintrack.user.repository.UserRepository;
import com.fadli.fintrack.common.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;

    @Transactional
    public User upsertGoogleUser(String googleSub, String email, String name, String pictureUrl) {
        if (googleSub == null || googleSub.isBlank()) {
            throw new IllegalArgumentException("Google subject identifier is missing");
        }
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Google email attribute is missing");
        }

        return userRepository.findByGoogleSub(googleSub)
                .or(() -> userRepository.findByEmail(email))
                .map(existing -> {
                    existing.setGoogleSub(googleSub);
                    existing.setEmail(email);
                    existing.setName(name);
                    existing.setPictureUrl(pictureUrl);
                    return userRepository.save(existing);
                })
                .orElseGet(() -> userRepository.save(
                        User.builder()
                                .googleSub(googleSub)
                                .email(email)
                                .name(name)
                                .pictureUrl(pictureUrl)
                                .build()
                ));
    }

    @Transactional(readOnly = true)
    public User getById(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }
}
