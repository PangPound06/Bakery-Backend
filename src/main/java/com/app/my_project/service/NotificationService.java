package com.app.my_project.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import com.app.my_project.common.NotificationEvent;
import com.app.my_project.entity.NotificationEntity;
import com.app.my_project.repository.NotificationRepository;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    /** หน้าเว็บแสดงล่าสุดไม่เกินเท่านี้ */
    static final int LIST_LIMIT = 30;

    private final NotificationRepository repository;
    private final TransactionTemplate newTransaction;

    public NotificationService(NotificationRepository repository, PlatformTransactionManager txManager) {
        this.repository = repository;
        this.newTransaction = new TransactionTemplate(txManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * บันทึกการแจ้งเตือนหลังธุรกรรมต้นทาง commit แล้วเท่านั้น — ถ้าต้นทาง rollback จะไม่มีการแจ้งเตือนผิด ๆ
     * บันทึกไม่สำเร็จ = แค่ log ไว้ ห้ามทำให้การจ่ายเงิน/อัปเดตออเดอร์ที่สำเร็จไปแล้วล้ม
     */
    @TransactionalEventListener(fallbackExecution = true)
    public void record(NotificationEvent event) {
        if (event.email() == null || event.email().isBlank())
            return;
        try {
            newTransaction.executeWithoutResult(s -> repository.save(NotificationEntity.from(event, now())));
        } catch (RuntimeException ex) {
            log.warn("บันทึกการแจ้งเตือนไม่สำเร็จ {} {} #{}: {}", event.kind(), event.stage(), event.refId(), ex.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public List<NotificationEntity> latest(String email) {
        return repository.findByEmailOrderByCreatedAtDescIdDesc(
                NotificationEntity.normalizeEmail(email), PageRequest.of(0, LIST_LIMIT));
    }

    @Transactional(readOnly = true)
    public long unreadCount(String email) {
        return repository.countByEmailAndReadAtIsNull(NotificationEntity.normalizeEmail(email));
    }

    /** false = ไม่พบ หรือไม่ใช่ของลูกค้าคนนี้ */
    @Transactional
    public boolean markRead(String email, Long id) {
        return repository.findByIdAndEmail(id, NotificationEntity.normalizeEmail(email))
                .map(n -> {
                    n.markRead(now());
                    return true;
                })
                .orElse(false);
    }

    @Transactional
    public int markAllRead(String email) {
        return repository.markAllRead(NotificationEntity.normalizeEmail(email), now());
    }

    private LocalDateTime now() {
        return LocalDateTime.now();
    }
}
