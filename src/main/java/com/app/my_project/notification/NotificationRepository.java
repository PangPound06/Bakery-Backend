package com.app.my_project.notification;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface NotificationRepository extends JpaRepository<NotificationEntity, Long> {

    List<NotificationEntity> findByEmailOrderByCreatedAtDescIdDesc(String email, Pageable page);

    long countByEmailAndReadAtIsNull(String email);

    /** ค้นด้วย id + เจ้าของ — ลูกค้าเห็น/แก้ได้เฉพาะของตัวเอง */
    Optional<NotificationEntity> findByIdAndEmail(Long id, String email);

    @Modifying
    @Query("update NotificationEntity n set n.readAt = :now where n.email = :email and n.readAt is null")
    int markAllRead(@Param("email") String email, @Param("now") LocalDateTime now);
}
