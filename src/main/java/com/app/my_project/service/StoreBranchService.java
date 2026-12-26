package com.app.my_project.service;

import com.app.my_project.common.GeoPoint;
import com.app.my_project.entity.StoreBranchEntity;
import com.app.my_project.repository.StoreBranchRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/** จัดการสาขาร้าน (CRUD) */
@Service
public class StoreBranchService {

    /** order เก่าของสาขาที่ถูกลบไปแล้ว */
    public static final String DELETED_NAME = "สาขาที่ลบแล้ว";

    private final StoreBranchRepository repo;

    public StoreBranchService(StoreBranchRepository repo) {
        this.repo = repo;
    }

    /** สาขาที่เปิดใช้งาน (หน้าลูกค้า) */
    public List<StoreBranchEntity> listActive() {
        return repo.findByActiveTrueOrderBySortOrderAscIdAsc();
    }

    /** ทุกสาขา (หน้า admin) */
    public List<StoreBranchEntity> listAll() {
        return repo.findAllByOrderBySortOrderAscIdAsc();
    }

    public Optional<StoreBranchEntity> findById(Long id) {
        return repo.findById(id);
    }

    /** สาขาที่เปิดอยู่และใกล้จุดนี้ที่สุด (ที่มีพิกัด) — ไม่มีหมุดลูกค้า = สาขาแรกที่มีพิกัด */
    public Optional<StoreBranchEntity> nearestTo(GeoPoint destination) {
        return listActive().stream()
                .filter(b -> b.getLatitude() != null && b.getLongitude() != null)
                .min(Comparator.comparingDouble(b -> destination == null ? 0
                        : destination.distanceTo(new GeoPoint(b.getLatitude(), b.getLongitude()))));
    }

    /** สาขาที่รับผิดชอบ order ออนไลน์: มารับที่ร้าน = สาขาที่เลือก · จัดส่ง = สาขาที่ใกล้หมุดที่สุด */
    public Long responsibleFor(Long pickupBranchId, GeoPoint destination) {
        return pickupBranchId != null ? pickupBranchId : nearestTo(destination).map(StoreBranchEntity::getId).orElse(null);
    }

    /** id → ชื่อ ของทุกสาขา */
    public Map<Long, String> names() {
        return listAll().stream().collect(Collectors.toMap(StoreBranchEntity::getId, StoreBranchEntity::getName));
    }

    /** ชื่อสาขาสำหรับแสดงผล — null = ไม่ระบุสาขา */
    public static String displayName(Map<Long, String> names, Long branchId) {
        return branchId == null ? null : names.getOrDefault(branchId, DELETED_NAME);
    }

    public StoreBranchEntity save(StoreBranchEntity b) {
        b.setUpdatedAt(LocalDateTime.now());
        return repo.save(b);
    }

    public boolean delete(Long id) {
        if (!repo.existsById(id)) return false;
        repo.deleteById(id);
        return true;
    }
}