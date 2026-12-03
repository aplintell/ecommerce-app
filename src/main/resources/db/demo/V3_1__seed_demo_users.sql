-- Demo accounts for the default profile only. Both use the password "demo-password-1".
-- The prod profile does not load this location.
INSERT INTO app_user (email, password_hash, display_name, enabled, created_at) VALUES
  ('demo@example.com', '{bcrypt}$2a$10$niZ0LKxm1KCvKm0Gya51lengj5GNOs8Q2M3hUieBlUgfE7.lPgxzG', 'Demo Shopper', TRUE, '2026-01-01 00:00:00'),
  ('disabled@example.com', '{bcrypt}$2a$10$qQWdYI9SU/NoQLN273tTb.tIm6P3fYTJf5wksWA7.I0QukY6DK2Em', 'Disabled Shopper', FALSE, '2026-01-01 00:00:00');
