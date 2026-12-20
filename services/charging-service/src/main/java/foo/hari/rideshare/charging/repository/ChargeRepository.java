package foo.hari.rideshare.charging.repository;

import foo.hari.rideshare.charging.entity.Charge;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.springframework.data.mongodb.core.query.Criteria.where;

@Repository
@RequiredArgsConstructor
public class ChargeRepository {

    private final MongoTemplate mongo;

    /** Returns false if this payment already has a charge. */
    public boolean create(Charge charge) {
        try {
            mongo.insert(charge);
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
    }

    /**
     * Takes the open charge that has been due the longest and counts an attempt. Nobody else gets
     * it during the lease. If this process dies, it becomes due again when the lease ends.
     */
    public Optional<Charge> claimDue(Instant now, Duration lease) {
        return Optional.ofNullable(mongo.findAndModify(
            Query.query(where("resultPublished").is(false).and("nextAttemptAt").lte(now))
                .with(Sort.by("nextAttemptAt")),
            new Update().set("nextAttemptAt", now.plus(lease)).inc("attempts", 1),
            FindAndModifyOptions.options().returnNew(true),
            Charge.class));
    }

    public void save(Charge charge) {
        mongo.save(charge);
    }
}
