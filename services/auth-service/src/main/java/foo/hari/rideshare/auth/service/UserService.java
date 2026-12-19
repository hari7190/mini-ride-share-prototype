package foo.hari.rideshare.auth.service;

import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import foo.hari.rideshare.auth.entity.User;
import foo.hari.rideshare.auth.repository.UserRepository;
import foo.hari.rideshare.auth.producer.UserCreatedKafkaProducer;
import org.springframework.security.crypto.password.PasswordEncoder;
import foo.hari.rideshare.auth.dto.UserCreatedEvent;
import java.time.LocalDateTime;

@Service
public class UserService {
    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserCreatedKafkaProducer userCreatedKafkaProducer;

    @Autowired
    private PasswordEncoder passwordEncoder;

    /** Open to anyone, so it only creates riders and drivers; see simulation/create_admin.py for admins. */
    public void createUser(User user) {
        if (user.getRole() != User.Role.RIDER && user.getRole() != User.Role.DRIVER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "role must be RIDER or DRIVER");
        }
        user.setId(null); // always a new user, never an update of an existing one
        // Hash the password before saving!
        user.setPassword(passwordEncoder.encode(user.getPassword()));
        user = userRepository.save(user);
        UserCreatedEvent userCreatedEvent = new UserCreatedEvent(
            user.getId().toString(),
            user.getUsername(),
            user.getRole().name(),
            LocalDateTime.now(),
            LocalDateTime.now()
        );
        userCreatedKafkaProducer.sendUserCreatedEvent(userCreatedEvent);
    }
}
