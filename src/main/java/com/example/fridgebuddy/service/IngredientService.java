package com.example.fridgebuddy.service;

import org.springframework.transaction.annotation.Transactional;
import com.example.fridgebuddy.model.Ingredient;
import com.example.fridgebuddy.model.IngredientStatus;
import com.example.fridgebuddy.model.User;
import com.example.fridgebuddy.repository.IngredientRepository;
import com.example.fridgebuddy.repository.UserRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
public class IngredientService {

    private final IngredientRepository ingredientRepository;
    private final NotificationService notificationService;
    private final UserRepository userRepository;

    public IngredientService(IngredientRepository ingredientRepository,
                             NotificationService notificationService,
                             UserRepository userRepository) {
        this.ingredientRepository = ingredientRepository;
        this.notificationService = notificationService;
        this.userRepository = userRepository;
    }

    // ✅ Add new ingredient
    public Ingredient addIngredient(Ingredient ingredient) {

        if (ingredient.getUser() == null || ingredient.getUser().getId() == null) {
            throw new IllegalArgumentException("User ID is required");
        }

        User user = userRepository.findById(ingredient.getUser().getId())
                .orElseThrow(() -> new RuntimeException("User not found"));

        ingredient.setUser(user);

        if (ingredient.getExpiryDate().isBefore(ingredient.getPurchaseDate())) {
            throw new IllegalArgumentException("Expiry date cannot be before purchase date.");
        }

        LocalDate today = LocalDate.now();

        // Set initial status
        if (ingredient.getExpiryDate().isBefore(today)) {
            ingredient.setStatus(IngredientStatus.EXPIRED);
        } else {
            ingredient.setStatus(IngredientStatus.AVAILABLE);
        }

        Ingredient saved = ingredientRepository.save(ingredient);

        // Generate notification if expiring within 3 days
        long days = ChronoUnit.DAYS.between(today, saved.getExpiryDate());

        if (days >= 0 && days <= 3) {
            String msg = saved.getName() + " is expiring on " + saved.getExpiryDate() + ".";
            notificationService.createNotification(msg, user, saved);
        }

        // Generate notification if already expired
        if (saved.getExpiryDate().isBefore(today)) {
            String msg = saved.getName() + " has expired on " + saved.getExpiryDate() + ".";
            notificationService.createNotification(msg, user, saved);
        }

        return saved;
    }

    // ✅ Fetch ingredients and automatically refresh status
    public List<Ingredient> getByUser(Long userId) {

        List<Ingredient> ingredients = ingredientRepository.findByUserId(userId);

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("User not found"));

        LocalDate today = LocalDate.now();

        for (Ingredient ingredient : ingredients) {

            // Never overwrite USED items
            if (ingredient.getStatus() == IngredientStatus.USED) {
                continue;
            }

            if (ingredient.getExpiryDate() == null) {
                continue;
            }

            if (ingredient.getExpiryDate().isBefore(today)) {
                ingredient.setStatus(IngredientStatus.EXPIRED);
            } else {
                ingredient.setStatus(IngredientStatus.AVAILABLE);
            }
        }

        ingredientRepository.saveAll(ingredients);

        // Reload updated data
        ingredients = ingredientRepository.findByUserId(userId);

        // Generate missing notifications
        notificationService.generateExpiryNotifications(user, ingredients);

        return ingredients;
    }

    // ✅ Delete ingredient and related notifications
    @Transactional
    public void deleteIngredient(Long id) {
        notificationService.deleteByIngredient(id);
        ingredientRepository.deleteById(id);
    }
}