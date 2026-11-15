package com.app.my_project.repository;

import com.app.my_project.entity.OrderCodeReservationEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderCodeReservationRepository extends JpaRepository<OrderCodeReservationEntity, String> {

    /**
     * หยิบเลขที่จองไว้ออกไปใช้ — คืน 1 เฉพาะคำขอที่ลบสำเร็จ
     * สองคำขอพร้อมกันจะมีแค่คำขอเดียวที่ได้เลขนี้ (อีกคำขอได้ 0 แล้วออกเลขใหม่)
     */
    @Modifying
    @Query("delete from OrderCodeReservationEntity r where r.key = :key and r.ordCode = :ordCode")
    int claim(@Param("key") String key, @Param("ordCode") String ordCode);
}
