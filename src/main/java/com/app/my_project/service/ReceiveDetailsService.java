package com.app.my_project.service;

import com.app.my_project.common.Fulfillment;
import com.app.my_project.delivery.GeoPoint;
import com.app.my_project.entity.StoreBranchEntity;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * ตรวจข้อมูลการรับสินค้าที่หน้า checkout ส่งมา แล้วแปลงเป็นค่าที่บันทึกลง order ได้
 *
 *  - จัดส่ง: ต้องมีที่อยู่ / มารับที่ร้าน: ต้องเลือกสาขาที่เปิดอยู่ (ไม่ต้องมีที่อยู่ ไม่มีค่าส่ง)
 *  - เบอร์โทร: ตัวเลข 9–10 หลักขึ้นต้นด้วย 0 (เก็บเป็นตัวเลขล้วน)
 *  - หมุดปลายทาง (จัดส่ง): ถ้าส่งมาต้องอยู่ในประเทศไทย — ใช้กับระบบติดตามการจัดส่ง
 *  - เวลารับ: ผ่าน ReceiveSlotService
 *
 * ข้อมูลทั้งหมดนี้เป็นข้อมูลเดียวจาก client ที่ checkout รับ — ราคาคิดที่ server เสมอ
 */
@Service
public class ReceiveDetailsService {

    static final int MAX_NAME = 100;
    static final int MAX_ADDRESS = 500;
    static final int MAX_NOTE = 500;

    private final StoreBranchService branchService;
    private final ReceiveSlotService slotService;

    public ReceiveDetailsService(StoreBranchService branchService, ReceiveSlotService slotService) {
        this.branchService = branchService;
        this.slotService = slotService;
    }

    /** ค่าดิบจาก request body */
    public record Request(String fulfillment, String name, String phone, String address, String note,
            String receiveAt, Long branchId, Double lat, Double lng) {

        /** ไม่มีหมุดปลายทาง (รับที่ร้าน / หน้าเว็บรุ่นเก่า) */
        public Request(String fulfillment, String name, String phone, String address, String note,
                String receiveAt, Long branchId) {
            this(fulfillment, name, phone, address, note, receiveAt, branchId, null, null);
        }
    }

    /**
     * ข้อมูลที่ตรวจแล้ว
     *
     * @param address   จัดส่ง = ที่อยู่ลูกค้า / รับที่ร้าน = "รับที่ร้าน: <สาขา>" (คัดลอกไว้เผื่อสาขาถูกแก้)
     * @param receiveAt null = เร็วที่สุด
     * @param branchId  เฉพาะรับที่ร้าน
     * @param destination หมุดปลายทาง เฉพาะจัดส่ง (null = ไม่ได้ปัก)
     */
    public record Details(Fulfillment fulfillment, String name, String phone, String address, String note,
            LocalDateTime receiveAt, Long branchId, GeoPoint destination) {
    }

    /** @throws InvalidReceiveDetailsException ข้อมูลไม่ครบ/ไม่ถูกต้อง (ข้อความบอกลูกค้าได้เลย) */
    public Details resolve(Request req) {
        Fulfillment fulfillment = Fulfillment.parse(req.fulfillment())
                .orElseThrow(() -> new InvalidReceiveDetailsException("กรุณาเลือกวิธีรับสินค้า"));

        String name = clean(req.name());
        if (name == null)
            throw new InvalidReceiveDetailsException("กรุณากรอกชื่อผู้รับ");
        if (name.length() > MAX_NAME)
            throw new InvalidReceiveDetailsException("ชื่อผู้รับยาวเกินไป");

        String phone = req.phone() == null ? "" : req.phone().replaceAll("\\D", "");
        if (!phone.matches("0\\d{8,9}"))
            throw new InvalidReceiveDetailsException("เบอร์โทรต้องเป็นตัวเลข 9–10 หลัก ขึ้นต้นด้วย 0");

        String note = clean(req.note());
        if (note != null && note.length() > MAX_NOTE)
            throw new InvalidReceiveDetailsException("หมายเหตุยาวได้ไม่เกิน " + MAX_NOTE + " ตัวอักษร");

        String address;
        Long branchId = null;
        GeoPoint destination = null;
        if (fulfillment == Fulfillment.PICKUP) {
            StoreBranchEntity branch = (req.branchId() == null ? null
                    : branchService.findById(req.branchId()).filter(StoreBranchEntity::isActive).orElse(null));
            if (branch == null)
                throw new InvalidReceiveDetailsException("กรุณาเลือกสาขาที่จะไปรับสินค้า");
            branchId = branch.getId();
            address = "รับที่ร้าน: " + branch.getName();
        } else {
            address = clean(req.address());
            if (address == null)
                throw new InvalidReceiveDetailsException("กรุณากรอกที่อยู่จัดส่ง");
            if (address.length() > MAX_ADDRESS)
                throw new InvalidReceiveDetailsException("ที่อยู่ยาวเกินไป");
            destination = GeoPoint.ofNullable(req.lat(), req.lng());
            if (destination != null && !destination.insideThailand())
                throw new InvalidReceiveDetailsException("ตำแหน่งจัดส่งต้องอยู่ในประเทศไทย กรุณาปักหมุดใหม่");
        }

        LocalDateTime receiveAt;
        try {
            receiveAt = slotService.resolve(req.receiveAt()).orElse(null);
        } catch (ReceiveSlotService.InvalidReceiveTimeException e) {
            throw new InvalidReceiveDetailsException(e.getMessage());
        }

        return new Details(fulfillment, name, phone, address, note, receiveAt, branchId, destination);
    }

    /** ตัดช่องว่างหัวท้าย / ว่าง = null */
    private static String clean(String s) {
        if (s == null)
            return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    public static class InvalidReceiveDetailsException extends RuntimeException {
        public InvalidReceiveDetailsException(String message) {
            super(message);
        }
    }
}
