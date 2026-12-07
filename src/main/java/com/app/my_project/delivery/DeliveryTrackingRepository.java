package com.app.my_project.delivery;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DeliveryTrackingRepository extends JpaRepository<DeliveryTrackingEntity, Long> {
}
