package vn.quanlythuctap.server.model;

import java.sql.*;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.time.LocalDateTime;
import vn.quanlythuctap.api.BusinessException;
import vn.quanlythuctap.api.AppTypes.*;

public final class MysqlStore implements WorkflowStore {
    private final WorkflowPipeline pipeline;
    @Override public void applyChange(Connection c,long id,DossierChange change)throws SQLException,BusinessException {
        if(c==null)throw new SQLException("Thay đổi hồ sơ phải nằm trong giao dịch bàn giao.");
        if(change.advisorId()!=null){try(var p=statement(c,"UPDATE ho_so_thuc_tap SET id_gvhd=? WHERE id_ho_so=?",change.advisorId(),id)){p.executeUpdate();}try(var p=statement(c,"UPDATE nguoi_phu_trach_ho_so SET trang_thai='KET_THUC',ngay_ket_thuc=CURRENT_DATE WHERE id_ho_so=? AND vai_tro_thuc_tap='GIANG_VIEN_HUONG_DAN'",id)){p.executeUpdate();}try(var p=statement(c,"INSERT INTO nguoi_phu_trach_ho_so(id_ho_so,id_tai_khoan,vai_tro_thuc_tap,ngay_bat_dau,trang_thai) VALUES(?,?,'GIANG_VIEN_HUONG_DAN',CURRENT_DATE,'HIEU_LUC')",id,change.advisorId())){p.executeUpdate();}}
        if(change.resetUnit())try(var p=statement(c,"UPDATE nguoi_phu_trach_ho_so SET trang_thai='KET_THUC',ngay_ket_thuc=CURRENT_DATE WHERE id_ho_so=? AND vai_tro_thuc_tap IN ('NGUOI_QUAN_LY_THUC_TAP','NGUOI_HUONG_DAN') AND trang_thai='HIEU_LUC'",id)){p.executeUpdate();}
        if(change.resetUnit()||change.organisationId()!=null)try(var p=statement(c,"UPDATE ho_so_thuc_tap SET id_don_vi_tt=? WHERE id_ho_so=?",change.organisationId(),id)){p.executeUpdate();}
        if(change.status()!=null)try(var p=statement(c,"UPDATE ho_so_thuc_tap SET trang_thai=? WHERE id_ho_so=?",change.status(),id)){p.executeUpdate();}
        if(change.endDate()!=null)try(var p=statement(c,"UPDATE ho_so_thuc_tap SET ngay_ket_thuc_thuc_te=? WHERE id_ho_so=?",change.endDate(),id)){p.executeUpdate();}
        for(var assignment:List.of(new Object[]{change.managerId(),"NGUOI_QUAN_LY_THUC_TAP"},new Object[]{change.instructorId(),"NGUOI_HUONG_DAN"})){if(assignment[0]==null)continue;
            try(var p=statement(c,"UPDATE nguoi_phu_trach_ho_so SET trang_thai='KET_THUC',ngay_ket_thuc=CURRENT_DATE WHERE id_ho_so=? AND vai_tro_thuc_tap=? AND trang_thai='HIEU_LUC'",id,assignment[1])){p.executeUpdate();}
            try(var p=statement(c,"INSERT INTO nguoi_phu_trach_ho_so(id_ho_so,id_tai_khoan,vai_tro_thuc_tap,ngay_bat_dau,trang_thai) VALUES(?,?,?,CURRENT_DATE,'HIEU_LUC')",id,assignment[0],assignment[1])){p.executeUpdate();}
        }
    }
    @Override public WorkflowPipeline pipeline(){return pipeline;}
    private final DocumentRepository documents;
    @Override public DocumentRepository documents(){return documents;}
    private final String url;
    private final String user;
    private final String password;
    private static final String ACTIVE = """
        AND v.hieu_luc_tu <= CURRENT_DATE
        AND (v.hieu_luc_den IS NULL OR v.hieu_luc_den >= CURRENT_DATE)
        """;
    private static final String HEAD_SCOPE = """
        EXISTS (SELECT 1 FROM vai_tro_theo_pham_vi v
                WHERE v.id_tai_khoan=? AND v.ma_vai_tro='TRUONG_KHOA'
                  AND v.id_don_vi=d.id_khoa
        """ + ACTIVE + ")";
    private static final String DEPUTY_SCOPE = """
        EXISTS (SELECT 1 FROM vai_tro_theo_pham_vi v
                WHERE v.id_tai_khoan=? AND v.ma_vai_tro='PHO_KHOA'
                  AND v.id_don_vi=d.id_khoa
        """ + ACTIVE + ")";
    private static final String DOSSIER = """
        FROM ho_so_thuc_tap h
        JOIN xet_dieu_kien x ON x.id_xet=h.id_xet
        JOIN sinh_vien s ON s.id_sinh_vien=x.id_sinh_vien
        JOIN tai_khoan t ON t.id_tai_khoan=s.id_tai_khoan
        JOIN ke_hoach_va_dot_thuc_tap d ON d.id_dot=x.id_dot
        LEFT JOIN don_vi_thuc_tap dv ON dv.id_don_vi_tt=h.id_don_vi_tt
        """;
    @FunctionalInterface private interface Mapper<T> { T map(ResultSet r) throws SQLException; }
    @FunctionalInterface private interface Transaction { void apply(Connection c) throws SQLException, BusinessException; }

    public MysqlStore(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
        pipeline=new WorkflowPipeline(url,user,password);
        documents=new DocumentRepository(new com.fasterxml.jackson.databind.ObjectMapper(),url,user,password).bind(this);
    }

    public void checkConnection() throws SQLException {
        try (Connection c = open(); PreparedStatement p = c.prepareStatement("SELECT 1 FROM tai_khoan LIMIT 1")) {
            p.executeQuery().close();
        }
    }

    private Connection open() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    private static PreparedStatement statement(Connection c, String sql, Object... args) throws SQLException {
        var p = c.prepareStatement(sql);
        try {
            for (int i = 0; i < args.length; i++) p.setObject(i + 1, args[i]);
            return p;
        } catch (SQLException e) {
            p.close();
            throw e;
        }
    }

    private <T> ArrayList<T> query(String sql, Mapper<T> mapper, Object... args) throws SQLException {
        var rows = new ArrayList<T>();
        try (var c = open(); var p = statement(c, sql, args); var r = p.executeQuery()) {
            while (r.next()) rows.add(mapper.map(r));
        }
        return rows;
    }

    private static long scalarLong(Connection c, String sql, Object... args) throws SQLException {
        try (var p = statement(c, sql, args); var r = p.executeQuery()) {
            if (!r.next()) throw new SQLException("Truy vấn không trả về giá trị số.");
            return r.getLong(1);
        }
    }

    @Override public Account byUsername(String username) throws SQLException {
        return account("t.ten_dang_nhap", username);
    }

    @Override public Account byId(long id) throws SQLException {
        return account("t.id_tai_khoan", id);
    }

    private Account account(String column, Object value) throws SQLException {
        String sql = """
            SELECT t.id_tai_khoan,t.ho_ten,t.mat_khau_bam,
             COALESCE((SELECT v.ma_vai_tro FROM vai_tro_theo_pham_vi v
                       WHERE v.id_tai_khoan=t.id_tai_khoan
                         AND v.hieu_luc_tu <= CURRENT_DATE
                         AND (v.hieu_luc_den IS NULL OR v.hieu_luc_den >= CURRENT_DATE)
                       ORDER BY CASE v.ma_vai_tro
                         WHEN 'QUAN_TRI' THEN 1
                         WHEN 'TRUONG_KHOA' THEN 2
                         WHEN 'NHAN_VIEN_DAO_TAO' THEN 3
                         WHEN 'NHAN_VIEN_CTSV' THEN 4
                         WHEN 'GIANG_VIEN_HUONG_DAN' THEN 5
                         WHEN 'SINH_VIEN' THEN 6
                         ELSE 7 END
                       LIMIT 1), '') AS role,
             EXISTS(SELECT 1 FROM vai_tro_theo_pham_vi v JOIN sinh_vien s ON s.id_tai_khoan=t.id_tai_khoan
                    WHERE v.id_tai_khoan=t.id_tai_khoan AND v.ma_vai_tro='SINH_VIEN' AND s.trang_thai_hoc='DANG_HOC'
            """ + ACTIVE + """
             ) AS sv,
             EXISTS(SELECT 1 FROM vai_tro_theo_pham_vi v WHERE v.id_tai_khoan=t.id_tai_khoan
                    AND v.ma_vai_tro='TRUONG_KHOA' AND v.id_don_vi IS NOT NULL
            """ + ACTIVE + ") AS tk FROM tai_khoan t WHERE t.trang_thai='HOAT_DONG' AND " + column + "=?";
        return query(sql, r -> new Account(r.getLong(1), r.getString(2), r.getString(3), r.getString(4),
                r.getBoolean(5), r.getBoolean(6)), value).stream().findFirst().orElse(null);
    }

    @Override public Round[] rounds(long accountId) throws SQLException {
        return query("""
            SELECT d.id_dot,d.ten_dot,x.ket_luan
            FROM xet_dieu_kien x
            JOIN sinh_vien s ON s.id_sinh_vien=x.id_sinh_vien
            JOIN ke_hoach_va_dot_thuc_tap d ON d.id_dot=x.id_dot
            WHERE s.id_tai_khoan=? AND d.id_khoa=s.id_khoa
              AND d.trang_thai='MO_DANG_KY'
              AND CURRENT_TIMESTAMP BETWEEN d.mo_dang_ky AND d.dong_dang_ky
            ORDER BY d.id_dot DESC LIMIT 500
            """, r -> new Round(r.getLong(1), r.getString(2), r.getString(3)), accountId).toArray(Round[]::new);
    }

    @Override public Organisation[] organisations() throws SQLException {
        return query("""
            SELECT id_don_vi_tt,ten_don_vi FROM don_vi_thuc_tap
            WHERE trang_thai='HOAT_DONG' ORDER BY ten_don_vi LIMIT 500
            """, r -> new Organisation(r.getLong(1), r.getString(2))).toArray(Organisation[]::new);
    }

    @Override public List<ManagedOrganisation> listManagedOrganisations() throws SQLException {
        return query("SELECT id_don_vi_tt,ten_don_vi,dia_chi,nguoi_dai_dien,dien_thoai,trang_thai FROM don_vi_thuc_tap ORDER BY id_don_vi_tt DESC LIMIT 2000",
                r->new ManagedOrganisation(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getString(6)));
    }

    @Override public ManagedOrganisation createManagedOrganisation(OrganisationDraft draft)
            throws SQLException, vn.quanlythuctap.api.ConflictException {
        long id;
        try(var c=open();var p=c.prepareStatement("INSERT INTO don_vi_thuc_tap(ten_don_vi,dia_chi,nguoi_dai_dien,dien_thoai,trang_thai) VALUES(?,?,?,?, 'HOAT_DONG')",Statement.RETURN_GENERATED_KEYS)) {
            p.setString(1,draft.name());p.setString(2,draft.address());p.setString(3,draft.representative());p.setString(4,draft.phone());p.executeUpdate();
            try(var keys=p.getGeneratedKeys()){if(!keys.next())throw new SQLException("Không lấy được mã đơn vị thực tập.");id=keys.getLong(1);}
        }
        return findManagedOrganisation(id);
    }

    @Override public ManagedOrganisation updateManagedOrganisation(long id,OrganisationDraft draft)
            throws SQLException,BusinessException,vn.quanlythuctap.api.ConflictException {
        try(var c=open();var p=statement(c,"UPDATE don_vi_thuc_tap SET ten_don_vi=?,dia_chi=?,nguoi_dai_dien=?,dien_thoai=? WHERE id_don_vi_tt=?",
                draft.name(),draft.address(),draft.representative(),draft.phone(),id)) {
            if(p.executeUpdate()!=1)throw new BusinessException("Không tìm thấy đơn vị thực tập.");
        }
        return findManagedOrganisation(id);
    }

    @Override public ManagedOrganisation changeManagedOrganisationStatus(long id,String status)
            throws SQLException,BusinessException {
        try(var c=open();var p=statement(c,"UPDATE don_vi_thuc_tap SET trang_thai=? WHERE id_don_vi_tt=?",status,id)) {
            if(p.executeUpdate()!=1)throw new BusinessException("Không tìm thấy đơn vị thực tập.");
        }
        return findManagedOrganisation(id);
    }

    private ManagedOrganisation findManagedOrganisation(long id)throws SQLException {
        return query("SELECT id_don_vi_tt,ten_don_vi,dia_chi,nguoi_dai_dien,dien_thoai,trang_thai FROM don_vi_thuc_tap WHERE id_don_vi_tt=?",
                r->new ManagedOrganisation(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getString(6)),id).stream().findFirst().orElse(null);
    }

    @Override public List<PlanRound> listPlanRounds(long accountId) throws SQLException {
        return query("""
            SELECT id_dot,id_khoa,ten_dot,hoc_ky,nam_hoc,ngay_bat_dau,ngay_ket_thuc,
                   mo_dang_ky,dong_dang_ky,lich_bao_cao,noi_dung_de_xuat,trang_thai
            FROM ke_hoach_va_dot_thuc_tap d
            WHERE EXISTS (SELECT 1 FROM vai_tro_theo_pham_vi v
                          WHERE v.id_tai_khoan=? AND v.ma_vai_tro IN
                            ('NHAN_VIEN_DAO_TAO','PHO_PHONG_DAO_TAO','NHAN_VIEN_CTSV','PHO_PHONG_CTSV','BAN_GIAM_HIEU','QUAN_TRI')
                            AND v.hieu_luc_tu<=CURRENT_DATE AND (v.hieu_luc_den IS NULL OR v.hieu_luc_den>=CURRENT_DATE))
               OR EXISTS (SELECT 1 FROM vai_tro_theo_pham_vi v
                          WHERE v.id_tai_khoan=? AND v.ma_vai_tro IN ('GIAO_VU','PHO_KHOA','TRUONG_KHOA') AND v.id_don_vi=d.id_khoa
                            AND v.hieu_luc_tu<=CURRENT_DATE AND (v.hieu_luc_den IS NULL OR v.hieu_luc_den>=CURRENT_DATE))
               OR EXISTS(SELECT 1 FROM sinh_vien sv WHERE sv.id_tai_khoan=? AND sv.id_khoa=d.id_khoa)
            ORDER BY id_dot DESC LIMIT 500
            """, MysqlStore::planRound, accountId, accountId, accountId);
    }

    @Override public List<PublishedGrade> listPublishedGrades(long studentAccountId) throws SQLException {
        return query("""
            SELECT k.id_ket_qua,d.hoc_ky,d.nam_hoc,d.ten_dot,k.diem_tong_ket,k.ket_luan,
                   COALESCE((SELECT GROUP_CONCAT(NULLIF(TRIM(p.nhan_xet_chung),'')
                                                 ORDER BY p.id_phieu SEPARATOR '\n')
                             FROM phieu_danh_gia p
                             WHERE p.id_ho_so=h.id_ho_so AND p.trang_thai='DA_XAC_NHAN'),''),
                   k.ngay_ghi_nhan
            FROM ket_qua_thuc_tap k
            JOIN ho_so_thuc_tap h ON h.id_ho_so=k.id_ho_so
            JOIN xet_dieu_kien x ON x.id_xet=h.id_xet
            JOIN sinh_vien s ON s.id_sinh_vien=x.id_sinh_vien
            JOIN ke_hoach_va_dot_thuc_tap d ON d.id_dot=x.id_dot
            WHERE s.id_tai_khoan=? AND k.trang_thai='DA_GHI_NHAN'
            ORDER BY k.ngay_ghi_nhan DESC,k.id_ket_qua DESC LIMIT 200
            """, r -> {
                Timestamp published = r.getTimestamp(8);
                return new PublishedGrade(r.getLong(1), r.getString(2), r.getString(3), r.getString(4),
                        r.getBigDecimal(5), r.getString(6), r.getString(7),
                        published == null ? null : published.toLocalDateTime());
            }, studentAccountId);
    }

    @Override public PlanRound createPlanRound(long actorAccountId, RoundDraft draft)
            throws SQLException, BusinessException {
        var admitted=WorkflowFlow.qualified(this,draft.departmentId());
        if(admitted.isEmpty())throw new BusinessException("Khoa chỉ được mở đợt sau khi nhận danh sách đủ điều kiện sơ bộ từ Nhà trường.");
        var actor=activeActor(actorAccountId);WorkflowFlow.role(actor,"GIAO_VU","QUAN_TRI");requireFacultyScope(actorAccountId,draft.departmentId());
        final long[] id = new long[1];
        transaction(c -> {
            requireDepartmentRole(c, actorAccountId,draft.departmentId(), "GIAO_VU","QUAN_TRI");
            try (var p = statement(c, """
                    SELECT 1 FROM don_vi_nha_truong
                    WHERE id_don_vi=? AND loai_don_vi='KHOA' AND trang_thai='HOAT_DONG' FOR UPDATE
                    """, draft.departmentId()); var r = p.executeQuery()) {
                if (!r.next()) throw new BusinessException("Khoa không tồn tại hoặc đã ngừng hoạt động.");
            }
            try (var p = c.prepareStatement("""
                    INSERT INTO ke_hoach_va_dot_thuc_tap
                    (id_khoa,ten_dot,hoc_ky,nam_hoc,ngay_bat_dau,ngay_ket_thuc,mo_dang_ky,
                     dong_dang_ky,lich_bao_cao,noi_dung_de_xuat,trang_thai)
                    VALUES (?,?,?,?,?,?,?,?,?,?,'NHAP')
                    """, Statement.RETURN_GENERATED_KEYS)) {
                p.setLong(1, draft.departmentId()); p.setString(2, draft.name());
                p.setString(3, draft.semester()); p.setString(4, draft.schoolYear());
                p.setDate(5, Date.valueOf(draft.startDate())); p.setDate(6, Date.valueOf(draft.endDate()));
                p.setTimestamp(7, Timestamp.valueOf(draft.opensAt()));
                p.setTimestamp(8, Timestamp.valueOf(draft.closesAt()));
                p.setTimestamp(9, Timestamp.valueOf(draft.reportAt())); p.setString(10, draft.proposal());
                p.executeUpdate();
                try (var keys = p.getGeneratedKeys()) {
                    if (!keys.next()) throw new SQLException("Không đọc được mã đợt mới.");
                    id[0] = keys.getLong(1);
                }
            }
            for(var student:admitted) {
                try(var p=statement(c,"INSERT INTO xet_dieu_kien(id_dot,id_sinh_vien,ket_luan,ly_do,thoi_gian_xet) VALUES(?,?,'DAT',?,CURRENT_TIMESTAMP)",id[0],student.studentId(),"Nhà trường đã bàn giao danh sách xét sơ bộ đạt.")){p.executeUpdate();}
            }
        });
        pipeline.change(WorkflowPipeline.round(id[0]),(c,old)->WorkflowFlow.move(this,old,actorAccountId,"TAO_KE_HOACH","PHO_KHOA",draft.departmentId(),null,draft.proposal(),"round:"+id[0],Map.of("stage","NHAP","admittedIds",admitted.stream().map(x->""+x.studentId()).collect(java.util.stream.Collectors.joining(",")))));
        return findPlanRound(id[0]);
    }

    @Override public PlanRound changePlanRoundStatus(long actorAccountId, long roundId, String status)
            throws SQLException, BusinessException {
        transaction(c -> {
            long departmentId;
            String current;
            LocalDateTime opensAt;
            LocalDateTime closesAt;
            try (var p = statement(c, """
                    SELECT id_khoa,trang_thai,mo_dang_ky,dong_dang_ky
                    FROM ke_hoach_va_dot_thuc_tap WHERE id_dot=? FOR UPDATE
                    """, roundId); var r = p.executeQuery()) {
                if (!r.next()) throw new BusinessException("Không tìm thấy đợt thực tập.");
                departmentId = r.getLong(1); current = r.getString(2);
                opensAt = r.getTimestamp(3).toLocalDateTime(); closesAt = r.getTimestamp(4).toLocalDateTime();
            }
            requireFacultyScope(actorAccountId,departmentId);
            WorkflowExtensions.roundGuard(this,c,roundId,status);
            switch (status) {
                case "CHO_PHE_DUYET" -> {
                    requireRole(c, actorAccountId, "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIAO_VU", "QUAN_TRI");
                    if (!current.equals("NHAP")) throw new BusinessException("Chỉ đợt nháp mới được gửi duyệt.");
                }
                case "DA_PHE_DUYET", "TU_CHOI" -> {
                    requireDepartmentRole(c, actorAccountId, departmentId, "TRUONG_KHOA", "QUAN_TRI");
                    if (!current.equals("CHO_PHE_DUYET")) throw new BusinessException("Đợt chưa chờ Trưởng khoa duyệt.");
                }
                case "MO_DANG_KY" -> {
                    requireRole(c, actorAccountId, "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIAO_VU", "QUAN_TRI");
                    if (!current.equals("DA_PHE_DUYET")) throw new BusinessException("Chỉ mở đợt đã được duyệt.");
                    LocalDateTime now = LocalDateTime.now();
                    if (now.isBefore(opensAt) || now.isAfter(closesAt))
                        throw new BusinessException("Thời gian đăng ký chưa đến hoặc đã kết thúc.");
                }
                case "DONG_DANG_KY" -> {
                    requireRole(c, actorAccountId, "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIAO_VU", "QUAN_TRI");
                    if (!current.equals("MO_DANG_KY")) throw new BusinessException("Đợt chưa mở đăng ký.");
                }
                case "KET_THUC" -> {
                    requireRole(c, actorAccountId, "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIAO_VU", "QUAN_TRI");
                    if (!current.equals("DONG_DANG_KY")) throw new BusinessException("Cần đóng đăng ký trước khi kết thúc đợt.");
                }
                case "HUY" -> {
                    requireRole(c, actorAccountId, "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIAO_VU", "QUAN_TRI");
                    if (!current.equals("NHAP") && !current.equals("CHO_PHE_DUYET")
                            && !current.equals("DA_PHE_DUYET"))
                        throw new BusinessException("Chỉ hủy được đợt nháp, chờ duyệt hoặc đã được duyệt.");
                }
                default -> throw new BusinessException("Trạng thái đợt không hợp lệ.");
            }
            WorkflowExtensions.roundAudit(this,c,roundId,actorAccountId,departmentId,status);
            try (var p = statement(c, "UPDATE ke_hoach_va_dot_thuc_tap SET trang_thai=? WHERE id_dot=?", status, roundId)) {
                p.executeUpdate();
            }
        });
        return findPlanRound(roundId);
    }

    private PlanRound findPlanRound(long id) throws SQLException {
        return query("""
            SELECT id_dot,id_khoa,ten_dot,hoc_ky,nam_hoc,ngay_bat_dau,ngay_ket_thuc,
                   mo_dang_ky,dong_dang_ky,lich_bao_cao,noi_dung_de_xuat,trang_thai
            FROM ke_hoach_va_dot_thuc_tap WHERE id_dot=?
            """, MysqlStore::planRound, id).stream().findFirst().orElse(null);
    }

    private static PlanRound planRound(ResultSet r) throws SQLException {
        return new PlanRound(r.getLong(1), r.getLong(2), r.getString(3), r.getString(4), r.getString(5),
                r.getDate(6).toLocalDate(), r.getDate(7).toLocalDate(), r.getTimestamp(8).toLocalDateTime(),
                r.getTimestamp(9).toLocalDateTime(), r.getTimestamp(10).toLocalDateTime(), r.getString(11), r.getString(12));
    }

    @Override public List<StudentSummary> listStudents(long departmentId) throws SQLException {
        String sql = """
            SELECT s.id_sinh_vien,s.id_tai_khoan,s.id_khoa,t.ten_dang_nhap,t.ho_ten,s.ma_sinh_vien,s.trang_thai_hoc
            FROM sinh_vien s JOIN tai_khoan t ON t.id_tai_khoan=s.id_tai_khoan
            WHERE t.trang_thai='HOAT_DONG' AND s.trang_thai_hoc='DANG_HOC'
            """ + (departmentId > 0 ? " AND s.id_khoa=?" : "") + " ORDER BY s.ma_sinh_vien LIMIT 1000";
        Mapper<StudentSummary> mapper = r -> new StudentSummary(r.getLong(1), r.getLong(2), r.getLong(3),
                r.getString(4), r.getString(5), r.getString(6), r.getString(7));
        return departmentId > 0 ? query(sql, mapper, departmentId) : query(sql, mapper);
    }

    @Override public List<DepartmentSummary> listDepartments() throws SQLException {
        return query("""
            SELECT id_don_vi,ten_don_vi FROM don_vi_nha_truong
            WHERE loai_don_vi='KHOA' AND trang_thai='HOAT_DONG' ORDER BY ten_don_vi
            """, r -> new DepartmentSummary(r.getLong(1), r.getString(2)));
    }

    @Override public List<ManagedAccount> listManagedAccounts() throws SQLException {
        return query("""
            SELECT t.id_tai_khoan,t.ten_dang_nhap,t.ho_ten,t.email,t.ma_vai_tro,t.trang_thai,
              (SELECT v.id_don_vi FROM vai_tro_theo_pham_vi v WHERE v.id_tai_khoan=t.id_tai_khoan
                AND v.ma_vai_tro=t.ma_vai_tro AND v.hieu_luc_tu<=CURRENT_DATE
                AND (v.hieu_luc_den IS NULL OR v.hieu_luc_den>=CURRENT_DATE)
                ORDER BY v.id_phan_quyen DESC LIMIT 1),
              (SELECT v.id_don_vi_tt FROM vai_tro_theo_pham_vi v WHERE v.id_tai_khoan=t.id_tai_khoan
                AND v.ma_vai_tro=t.ma_vai_tro AND v.hieu_luc_tu<=CURRENT_DATE
                AND (v.hieu_luc_den IS NULL OR v.hieu_luc_den>=CURRENT_DATE)
                ORDER BY v.id_phan_quyen DESC LIMIT 1)
            FROM tai_khoan t ORDER BY t.id_tai_khoan DESC LIMIT 2000
            """, r -> new ManagedAccount(r.getLong(1), r.getString(2), r.getString(3), r.getString(4),
                r.getString(5), r.getString(6), nullableLong(r, 7), nullableLong(r, 8)));
    }

    @Override public ManagedAccount createManagedAccount(AccountDraft draft)
            throws SQLException, BusinessException, vn.quanlythuctap.api.ConflictException {
        String hash = Passwords.encode(draft.password().toCharArray());
        try (var c = open()) {
            c.setAutoCommit(false);
            try {
                long id;
                try (var p = c.prepareStatement("INSERT INTO tai_khoan(ten_dang_nhap,mat_khau_bam,ma_vai_tro,ho_ten,email,trang_thai) VALUES(?,?,?,?,?,'HOAT_DONG')",
                        Statement.RETURN_GENERATED_KEYS)) {
                    p.setString(1, draft.username()); p.setString(2, hash); p.setString(3, draft.role());
                    p.setString(4, draft.fullName()); p.setString(5, draft.email()); p.executeUpdate();
                    try (var keys = p.getGeneratedKeys()) { if (!keys.next()) throw new SQLException("Không lấy được mã tài khoản vừa tạo."); id = keys.getLong(1); }
                }
                insertRoleScope(c, id, draft.role(), draft.facultyId(), draft.internshipUnitId());
                c.commit();
            } catch (SQLException | BusinessException | RuntimeException e) {
                try { c.rollback(); } catch (SQLException rollback) { e.addSuppressed(rollback); }
                if (e instanceof SQLException sql && duplicate(sql))
                    throw new vn.quanlythuctap.api.ConflictException("Tên đăng nhập đã tồn tại hoặc phạm vi không hợp lệ.");
                throw e;
            }
        }
        return findManagedAccountByUsername(draft.username());
    }

    @Override public ManagedAccount updateManagedAccount(long id, AccountDraft draft)
            throws SQLException, BusinessException, vn.quanlythuctap.api.ConflictException {
        try (var c = open()) {
            c.setAutoCommit(false);
            try {
                boolean hasStudent;
                try (var p = statement(c, "SELECT EXISTS(SELECT 1 FROM sinh_vien WHERE id_tai_khoan=?)", id);
                     var r = p.executeQuery()) { r.next(); hasStudent = r.getBoolean(1); }
                try (var p=statement(c,"SELECT ma_vai_tro,trang_thai FROM tai_khoan WHERE id_tai_khoan=? FOR UPDATE",id);var r=p.executeQuery()) {
                    if(!r.next())throw new BusinessException("Không tìm thấy tài khoản.");
                    boolean removingAdmin=r.getString(1).equals("QUAN_TRI")&&(!draft.role().equals("QUAN_TRI")||!draft.status().equals("HOAT_DONG"));
                    if(removingAdmin)try(var count=statement(c,"SELECT COUNT(*) FROM tai_khoan WHERE ma_vai_tro='QUAN_TRI' AND trang_thai='HOAT_DONG' AND id_tai_khoan<>?",id);var n=count.executeQuery()){
                        n.next();if(n.getLong(1)==0)throw new BusinessException("Không thể hạ quyền hoặc khóa quản trị viên cuối cùng đang hoạt động.");
                    }
                }
                if (hasStudent && !draft.role().equals("SINH_VIEN"))
                    throw new BusinessException("Tài khoản đang gắn với hồ sơ sinh viên nên không thể đổi sang vai trò khác.");
                String sql = draft.password() == null || draft.password().isBlank()
                        ? "UPDATE tai_khoan SET ho_ten=?,email=?,ma_vai_tro=?,trang_thai=? WHERE id_tai_khoan=?"
                        : "UPDATE tai_khoan SET ho_ten=?,email=?,ma_vai_tro=?,trang_thai=?,mat_khau_bam=? WHERE id_tai_khoan=?";
                try (var p = c.prepareStatement(sql)) {
                    p.setString(1, draft.fullName()); p.setString(2, draft.email()); p.setString(3, draft.role());
                    p.setString(4, draft.status());
                    if (draft.password() == null || draft.password().isBlank()) p.setLong(5, id);
                    else { p.setString(5, Passwords.encode(draft.password().toCharArray())); p.setLong(6, id); }
                    if (p.executeUpdate() != 1) throw new BusinessException("Không tìm thấy tài khoản.");
                }
                try (var p = statement(c, "UPDATE vai_tro_theo_pham_vi SET hieu_luc_den=DATE_SUB(CURRENT_DATE,INTERVAL 1 DAY) WHERE id_tai_khoan=? AND (hieu_luc_den IS NULL OR hieu_luc_den>=CURRENT_DATE)", id)) { p.executeUpdate(); }
                insertRoleScope(c, id, draft.role(), draft.facultyId(), draft.internshipUnitId());
                c.commit();
            } catch (SQLException | BusinessException | RuntimeException e) {
                try { c.rollback(); } catch (SQLException rollback) { e.addSuppressed(rollback); }
                if (e instanceof SQLException sqlError && duplicate(sqlError))
                    throw new vn.quanlythuctap.api.ConflictException("Không cập nhật được tài khoản do dữ liệu trùng hoặc phạm vi không hợp lệ.");
                throw e;
            }
        }
        return findManagedAccount(id);
    }

    @Override public List<StudentProfile> listStudentProfiles(String search, Long facultyId) throws SQLException {
        String query = search == null ? "" : search.trim();
        String sql = """
            SELECT s.id_sinh_vien,s.id_tai_khoan,t.ten_dang_nhap,t.ho_ten,t.email,s.ma_sinh_vien,
                   s.id_khoa,d.ten_don_vi,s.lop,s.nganh,s.ngay_sinh,s.trang_thai_hoc,t.trang_thai
            FROM sinh_vien s JOIN tai_khoan t ON t.id_tai_khoan=s.id_tai_khoan
            JOIN don_vi_nha_truong d ON d.id_don_vi=s.id_khoa WHERE 1=1
            """ + (facultyId == null ? "" : " AND s.id_khoa=?")
                + (query.isBlank() ? "" : " AND (t.ho_ten LIKE ? OR s.ma_sinh_vien LIKE ? OR s.lop LIKE ? OR s.nganh LIKE ? OR t.ten_dang_nhap LIKE ?)")
                + " ORDER BY s.ma_sinh_vien LIMIT 2000";
        var args = new ArrayList<Object>();
        if (facultyId != null) args.add(facultyId);
        if (!query.isBlank()) { String pattern = "%" + query + "%"; for (int i=0;i<5;i++) args.add(pattern); }
        return query(sql, r -> new StudentProfile(r.getLong(1), r.getLong(2), r.getString(3), r.getString(4),
                r.getString(5), r.getString(6), r.getLong(7), r.getString(8), r.getString(9), r.getString(10),
                r.getDate(11).toLocalDate(), r.getString(12), r.getString(13)), args.toArray());
    }

    @Override public StudentProfile createStudentProfile(StudentDraft draft)
            throws SQLException, BusinessException, vn.quanlythuctap.api.ConflictException {
        long id;
        try (var c = open()) {
            c.setAutoCommit(false);
            try {
                long accountId;
                try (var p = c.prepareStatement("INSERT INTO tai_khoan(ten_dang_nhap,mat_khau_bam,ma_vai_tro,ho_ten,email,trang_thai) VALUES(?,?, 'SINH_VIEN',?,?, 'HOAT_DONG')",
                        Statement.RETURN_GENERATED_KEYS)) {
                    p.setString(1,draft.username()); p.setString(2,Passwords.encode(draft.password().toCharArray()));
                    p.setString(3,draft.fullName()); p.setString(4,draft.email()); p.executeUpdate();
                    try (var keys=p.getGeneratedKeys()) { if(!keys.next()) throw new SQLException("Không lấy được mã tài khoản sinh viên."); accountId=keys.getLong(1); }
                }
                try (var p = c.prepareStatement("INSERT INTO sinh_vien(id_tai_khoan,id_khoa,ma_sinh_vien,lop,nganh,ngay_sinh,trang_thai_hoc) VALUES(?,?,?,?,?,?,?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    p.setLong(1,accountId); p.setLong(2,draft.facultyId()); p.setString(3,draft.studentCode());
                    p.setString(4,draft.className()); p.setString(5,draft.major()); p.setDate(6,Date.valueOf(draft.birthDate()));
                    p.setString(7,draft.studyStatus()); p.executeUpdate();
                    try (var keys=p.getGeneratedKeys()) { if(!keys.next()) throw new SQLException("Không lấy được mã hồ sơ sinh viên."); id=keys.getLong(1); }
                }
                insertRoleScope(c, accountId, "SINH_VIEN", draft.facultyId(), null);
                c.commit();
            } catch (SQLException | BusinessException | RuntimeException e) {
                try { c.rollback(); } catch (SQLException rollback) { e.addSuppressed(rollback); }
                if (e instanceof SQLException sql && duplicate(sql))
                    throw new vn.quanlythuctap.api.ConflictException("Tên đăng nhập hoặc mã sinh viên đã tồn tại; kiểm tra lại dữ liệu.");
                throw e;
            }
        }
        return listStudentProfiles("", null).stream().filter(s -> s.id() == id).findFirst()
                .orElseThrow(() -> new SQLException("Không đọc được hồ sơ sinh viên vừa tạo."));
    }

    @Override public StudentProfile updateStudentProfile(long id, StudentDraft draft)
            throws SQLException, BusinessException, vn.quanlythuctap.api.ConflictException {
        try (var c = open()) {
            c.setAutoCommit(false);
            try {
                long accountId;
                try (var p = statement(c, "SELECT id_tai_khoan FROM sinh_vien WHERE id_sinh_vien=? FOR UPDATE", id);
                     var r=p.executeQuery()) { if(!r.next()) throw new BusinessException("Không tìm thấy hồ sơ sinh viên."); accountId=r.getLong(1); }
                String accountSql = draft.password() == null || draft.password().isBlank()
                        ? "UPDATE tai_khoan SET ho_ten=?,email=? WHERE id_tai_khoan=?"
                        : "UPDATE tai_khoan SET ho_ten=?,email=?,mat_khau_bam=? WHERE id_tai_khoan=?";
                try (var p=c.prepareStatement(accountSql)) {
                    p.setString(1,draft.fullName()); p.setString(2,draft.email());
                    if(draft.password()==null||draft.password().isBlank()) p.setLong(3,accountId);
                    else { p.setString(3,Passwords.encode(draft.password().toCharArray())); p.setLong(4,accountId); }
                    p.executeUpdate();
                }
                try (var p=statement(c,"UPDATE sinh_vien SET id_khoa=?,ma_sinh_vien=?,lop=?,nganh=?,ngay_sinh=?,trang_thai_hoc=? WHERE id_sinh_vien=?",
                        draft.facultyId(),draft.studentCode(),draft.className(),draft.major(),Date.valueOf(draft.birthDate()),draft.studyStatus(),id)) {
                    if(p.executeUpdate()!=1) throw new BusinessException("Không tìm thấy hồ sơ sinh viên.");
                }
                try (var p=statement(c,"UPDATE vai_tro_theo_pham_vi SET id_don_vi=? WHERE id_tai_khoan=? AND ma_vai_tro='SINH_VIEN' AND (hieu_luc_den IS NULL OR hieu_luc_den>=CURRENT_DATE)",draft.facultyId(),accountId)) { p.executeUpdate(); }
                c.commit();
            } catch (SQLException | BusinessException | RuntimeException e) {
                try { c.rollback(); } catch (SQLException rollback) { e.addSuppressed(rollback); }
                if (e instanceof SQLException sql && duplicate(sql))
                    throw new vn.quanlythuctap.api.ConflictException("Mã sinh viên đã được sử dụng.");
                throw e;
            }
        }
        return listStudentProfiles("", null).stream().filter(s -> s.id() == id).findFirst()
                .orElseThrow(() -> new BusinessException("Không tìm thấy hồ sơ sinh viên."));
    }

    private void insertRoleScope(Connection c, long accountId, String role, Long facultyId, Long internshipUnitId)
            throws SQLException, BusinessException {
        try (var p=statement(c,"INSERT INTO vai_tro_theo_pham_vi(id_tai_khoan,id_don_vi,id_don_vi_tt,ma_vai_tro,hieu_luc_tu,hieu_luc_den) VALUES(?,?,?,?,CURRENT_DATE,NULL)",
                accountId,facultyId,internshipUnitId,role)) { p.executeUpdate(); }
    }

    private ManagedAccount findManagedAccount(long id) throws SQLException {
        return query("""
            SELECT t.id_tai_khoan,t.ten_dang_nhap,t.ho_ten,t.email,t.ma_vai_tro,t.trang_thai,
              (SELECT v.id_don_vi FROM vai_tro_theo_pham_vi v WHERE v.id_tai_khoan=t.id_tai_khoan AND v.ma_vai_tro=t.ma_vai_tro
                AND v.hieu_luc_tu<=CURRENT_DATE AND (v.hieu_luc_den IS NULL OR v.hieu_luc_den>=CURRENT_DATE) ORDER BY v.id_phan_quyen DESC LIMIT 1),
              (SELECT v.id_don_vi_tt FROM vai_tro_theo_pham_vi v WHERE v.id_tai_khoan=t.id_tai_khoan AND v.ma_vai_tro=t.ma_vai_tro
                AND v.hieu_luc_tu<=CURRENT_DATE AND (v.hieu_luc_den IS NULL OR v.hieu_luc_den>=CURRENT_DATE) ORDER BY v.id_phan_quyen DESC LIMIT 1)
            FROM tai_khoan t WHERE t.id_tai_khoan=?
            """, r -> new ManagedAccount(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getString(6),nullableLong(r,7),nullableLong(r,8)),id)
                .stream().findFirst().orElse(null);
    }

    private ManagedAccount findManagedAccountByUsername(String username) throws SQLException {
        return query("""
            SELECT t.id_tai_khoan,t.ten_dang_nhap,t.ho_ten,t.email,t.ma_vai_tro,t.trang_thai,
              (SELECT v.id_don_vi FROM vai_tro_theo_pham_vi v WHERE v.id_tai_khoan=t.id_tai_khoan AND v.ma_vai_tro=t.ma_vai_tro
                AND v.hieu_luc_tu<=CURRENT_DATE AND (v.hieu_luc_den IS NULL OR v.hieu_luc_den>=CURRENT_DATE) ORDER BY v.id_phan_quyen DESC LIMIT 1),
              (SELECT v.id_don_vi_tt FROM vai_tro_theo_pham_vi v WHERE v.id_tai_khoan=t.id_tai_khoan AND v.ma_vai_tro=t.ma_vai_tro
                AND v.hieu_luc_tu<=CURRENT_DATE AND (v.hieu_luc_den IS NULL OR v.hieu_luc_den>=CURRENT_DATE) ORDER BY v.id_phan_quyen DESC LIMIT 1)
            FROM tai_khoan t WHERE t.ten_dang_nhap=?
            """, r -> new ManagedAccount(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getString(6),nullableLong(r,7),nullableLong(r,8)),username)
                .stream().findFirst().orElse(null);
    }

    @Override public List<EligibilityResult> listEligibility(long roundId) throws SQLException {
        record Partial(long id, long studentId, String code, String name, String conclusion, String reason,
                       LocalDateTime checkedAt, Criterion criterion) {}
        var rows = query("""
            SELECT x.id_xet,s.id_sinh_vien,s.ma_sinh_vien,t.ho_ten,x.ket_luan,x.ly_do,x.thoi_gian_xet,
                   c.id_chi_tiet,c.ten_tieu_chi,c.nguong_ap_dung,c.gia_tri_doi_chieu,c.nguon_minh_chung,
                   c.ket_qua,c.thoi_gian_xac_nhan
            FROM xet_dieu_kien x JOIN sinh_vien s ON s.id_sinh_vien=x.id_sinh_vien
            JOIN tai_khoan t ON t.id_tai_khoan=s.id_tai_khoan
            LEFT JOIN chi_tiet_xet_dieu_kien c ON c.id_xet=x.id_xet
            WHERE x.id_dot=? ORDER BY s.ma_sinh_vien,c.thoi_gian_xac_nhan,c.id_chi_tiet
            """, r -> new Partial(r.getLong(1), r.getLong(2), r.getString(3), r.getString(4),
                    r.getString(5), r.getString(6), r.getTimestamp(7).toLocalDateTime(),
                    r.getObject(8) == null ? null : new Criterion(r.getLong(8), r.getString(9), r.getString(10),
                            r.getString(11), r.getString(12), "DAT".equals(r.getString(13)),
                            r.getTimestamp(14).toLocalDateTime())), roundId);
        Map<Long, EligibilityResult> grouped = new LinkedHashMap<>();
        for (var row : rows) {
            var old = grouped.get(row.studentId());
            var criteria = old == null ? new ArrayList<Criterion>() : new ArrayList<>(old.criteria());
            if (row.criterion() != null) criteria.add(row.criterion());
            grouped.put(row.studentId(), new EligibilityResult(row.id(), roundId, row.studentId(), row.code(),
                    row.name(), row.conclusion(), row.reason(), row.checkedAt(), List.copyOf(criteria)));
        }
        return List.copyOf(grouped.values());
    }

    @Override public EligibilityResult saveEligibility(long actorAccountId, long roundId, EligibilityDraft draft)
            throws SQLException, BusinessException {
        long id = saveEligibilityRow(actorAccountId, roundId, draft);
        return listEligibility(roundId).stream().filter(row -> row.id() == id).findFirst()
                .orElseThrow(() -> new SQLException("Không đọc được kết quả xét vừa lưu."));
    }

    private long saveEligibilityRow(long actorAccountId, long roundId, EligibilityDraft draft)
            throws SQLException, BusinessException {
        final long[] resultId = new long[1];
        transaction(c -> {
            requireRole(c, actorAccountId, "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "GIAO_VU", "QUAN_TRI");
            long departmentId;
            try (var p = statement(c, "SELECT id_khoa FROM sinh_vien WHERE id_sinh_vien=? AND trang_thai_hoc='DANG_HOC' FOR UPDATE",
                    draft.studentId()); var r = p.executeQuery()) {
                if (!r.next()) throw new BusinessException("Không tìm thấy sinh viên đang học.");
                departmentId = r.getLong(1);
            }
            try (var p = statement(c, "SELECT 1 FROM ke_hoach_va_dot_thuc_tap WHERE id_dot=? AND id_khoa=? FOR UPDATE",
                    roundId, departmentId); var r = p.executeQuery()) {
                if (!r.next()) throw new BusinessException("Sinh viên và đợt không cùng Khoa.");
            }
            try (var p = statement(c, """
                    SELECT h.id_ho_so FROM xet_dieu_kien x
                    JOIN ho_so_thuc_tap h ON h.id_xet=x.id_xet
                    WHERE x.id_dot=? AND x.id_sinh_vien=? FOR UPDATE
                    """, roundId, draft.studentId()); var r = p.executeQuery()) {
                if (r.next()) throw new BusinessException("Không thể sửa kết quả xét sau khi sinh viên đã nộp hồ sơ.");
            }
            try (var p = statement(c, """
                    INSERT INTO xet_dieu_kien(id_dot,id_sinh_vien,ket_luan,ly_do,thoi_gian_xet)
                    VALUES (?,?,?,?,CURRENT_TIMESTAMP)
                    ON DUPLICATE KEY UPDATE ket_luan=VALUES(ket_luan),ly_do=VALUES(ly_do),thoi_gian_xet=CURRENT_TIMESTAMP
                    """, roundId, draft.studentId(), draft.eligible() ? "DAT" : "KHONG_DAT", draft.reason())) {
                p.executeUpdate();
            }
            try (var p = statement(c, "SELECT id_xet FROM xet_dieu_kien WHERE id_dot=? AND id_sinh_vien=?",
                    roundId, draft.studentId()); var r = p.executeQuery()) {
                if (!r.next()) throw new SQLException("Không đọc được mã xét điều kiện.");
                resultId[0] = r.getLong(1);
            }
            try (var p = statement(c, "DELETE FROM chi_tiet_xet_dieu_kien WHERE id_xet=?", resultId[0])) {
                p.executeUpdate();
            }
            for (var criterion : draft.criteria()) {
                try (var p = statement(c, """
                        INSERT INTO chi_tiet_xet_dieu_kien
                        (id_xet,id_nguoi_xac_nhan,ten_tieu_chi,nguong_ap_dung,gia_tri_doi_chieu,
                         nguon_minh_chung,ket_qua,thoi_gian_xac_nhan)
                        VALUES (?,?,?,?,?,?,?,CURRENT_TIMESTAMP)
                        """, resultId[0], actorAccountId, criterion.name(), criterion.threshold(),
                        criterion.comparedValue(), criterion.evidence(), criterion.passed() ? "DAT" : "KHONG_DAT")) {
                    p.executeUpdate();
                }
            }
        });
        return resultId[0];
    }

    @Override public Dossier[] dossiers(long accountId) throws SQLException {
        return listWorkflowDossiers(accountId).stream().map(d->new Dossier(d.id(),d.studentName(),d.roundName(),d.organisationName(),d.position(),d.description(),d.status())).toArray(Dossier[]::new);
    }

    @Override public List<DossierItem> listWorkflowDossiers(long accountId) throws SQLException {
        var rows=query("""
            SELECT h.id_ho_so,d.id_dot,s.id_sinh_vien,s.id_tai_khoan,t.ho_ten,s.ma_sinh_vien,d.ten_dot,
                   h.id_don_vi_tt,COALESCE(dv.ten_don_vi,'Chưa có đơn vị'),h.vi_tri_cong_viec,h.mo_ta_cong_viec,h.trang_thai,
                   h.id_gvhd,COALESCE(gv.ho_ten,''),h.ngay_nop
            """ + DOSSIER + " LEFT JOIN tai_khoan gv ON gv.id_tai_khoan=h.id_gvhd WHERE s.id_tai_khoan=? OR EXISTS (" + """
                SELECT 1 FROM vai_tro_theo_pham_vi v WHERE v.id_tai_khoan=? AND v.id_don_vi=d.id_khoa
                AND v.ma_vai_tro IN ('GIAO_VU','PHO_KHOA','TRUONG_KHOA')
            """ + ACTIVE + ") OR EXISTS (" + """
                SELECT 1 FROM nguoi_phu_trach_ho_so p WHERE p.id_ho_so=h.id_ho_so AND p.id_tai_khoan=?
                AND p.trang_thai='HIEU_LUC' AND p.ngay_bat_dau<=CURRENT_DATE AND (p.ngay_ket_thuc IS NULL OR p.ngay_ket_thuc>=CURRENT_DATE)
            ) OR EXISTS (
                SELECT 1 FROM vai_tro_theo_pham_vi v WHERE v.id_tai_khoan=? AND v.id_don_vi_tt=h.id_don_vi_tt
                AND v.ma_vai_tro IN ('DON_VI_THUC_TAP','NGUOI_TIEP_NHAN')
            """ + ACTIVE + ") OR EXISTS (" + """
                SELECT 1 FROM vai_tro_theo_pham_vi v WHERE v.id_tai_khoan=?
                AND v.ma_vai_tro IN ('NHAN_VIEN_DAO_TAO','PHO_PHONG_DAO_TAO','NHAN_VIEN_CTSV','PHO_PHONG_CTSV','HANH_CHINH','BAN_GIAM_HIEU','QUAN_TRI')
            """ + ACTIVE + ") ORDER BY h.id_ho_so DESC",
            r->new DossierItem(r.getLong(1),r.getLong(2),r.getLong(3),r.getLong(4),r.getString(5),r.getString(6),r.getString(7),nullableLong(r,8),r.getString(9),r.getString(10),r.getString(11),r.getString(12),nullableLong(r,13),r.getString(14),r.getTimestamp(15).toLocalDateTime()),accountId,accountId,accountId,accountId,accountId);
        var result=new ArrayList<DossierItem>();
        for(var d:rows) {
            String phase=pipeline.read(WorkflowPipeline.dossier(d.id())).get("stage");
            String status=java.util.Set.of("CHO_BO_SUNG","KHONG_DU_DIEU_KIEN","CHO_XU_LY_NGOAI_LE").contains(phase)?phase:d.status();
            result.add(new DossierItem(d.id(),d.roundId(),d.studentId(),d.studentAccountId(),d.studentName(),d.studentCode(),d.roundName(),d.organisationId(),d.organisationName(),d.position(),d.description(),status,d.advisorAccountId(),d.advisorName(),d.submittedAt()));
        }
        return List.copyOf(result);
    }

    @Override public Optional<PublicDossierStatus> findPublicDossierByStudentCode(String studentCode) throws SQLException {
        List<PublicDossierStatus> matches = query("""
            SELECT d.ten_dot,h.trang_thai,h.ngay_nop
            """ + DOSSIER + " WHERE UPPER(s.ma_sinh_vien)=UPPER(?) " +
                "ORDER BY h.ngay_nop DESC,h.id_ho_so DESC LIMIT 1",
            r -> new PublicDossierStatus(r.getString(1), r.getString(2),
                    r.getTimestamp(3) == null ? null : r.getTimestamp(3).toLocalDateTime()), studentCode);
        return matches.stream().findFirst();
    }

    private static Long nullableLong(ResultSet r, int column) throws SQLException {
        long value = r.getLong(column);
        return r.wasNull() ? null : value;
    }

    @Override public List<UserSummary> listAdvisors() throws SQLException {
        return query("""
            SELECT DISTINCT t.id_tai_khoan,t.ho_ten,v.ma_vai_tro
            FROM tai_khoan t JOIN vai_tro_theo_pham_vi v ON v.id_tai_khoan=t.id_tai_khoan
            WHERE t.trang_thai='HOAT_DONG' AND v.ma_vai_tro='GIANG_VIEN_HUONG_DAN'
              AND v.hieu_luc_tu<=CURRENT_DATE AND (v.hieu_luc_den IS NULL OR v.hieu_luc_den>=CURRENT_DATE)
            ORDER BY t.ho_ten LIMIT 500
            """, r -> new UserSummary(r.getLong(1), r.getString(2), r.getString(3)));
    }

    @Override public void assignAdvisor(long actorAccountId, long dossierId, long advisorAccountId)
            throws SQLException, BusinessException {
        transaction(c -> {
            requireDossierManager(c, actorAccountId, dossierId);
            try (var p = statement(c, """
                    SELECT 1 FROM vai_tro_theo_pham_vi v JOIN tai_khoan t ON t.id_tai_khoan=v.id_tai_khoan
                    WHERE v.id_tai_khoan=? AND t.trang_thai='HOAT_DONG'
                      AND v.ma_vai_tro='GIANG_VIEN_HUONG_DAN'
                      AND v.hieu_luc_tu<=CURRENT_DATE AND (v.hieu_luc_den IS NULL OR v.hieu_luc_den>=CURRENT_DATE)
                    """, advisorAccountId); var r = p.executeQuery()) {
                if (!r.next()) throw new BusinessException("Tài khoản được chọn không có vai trò GVHD đang hoạt động.");
            }
            long roundId;
            try (var p = statement(c, """
                    SELECT x.id_dot FROM ho_so_thuc_tap h JOIN xet_dieu_kien x ON x.id_xet=h.id_xet
                    WHERE h.id_ho_so=? FOR UPDATE
                    """, dossierId); var r = p.executeQuery()) {
                if (!r.next()) throw new BusinessException("Không tìm thấy hồ sơ.");
                roundId = r.getLong(1);
            }
            try (var p = statement(c, """
                    UPDATE nguoi_phu_trach_ho_so SET trang_thai='KET_THUC',ngay_ket_thuc=CURRENT_DATE
                    WHERE id_ho_so=? AND vai_tro_thuc_tap='GIANG_VIEN_HUONG_DAN' AND trang_thai='HIEU_LUC'
                    """, dossierId)) { p.executeUpdate(); }
            try (var p = statement(c, "UPDATE ho_so_thuc_tap SET id_gvhd=? WHERE id_ho_so=?", advisorAccountId, dossierId)) {
                p.executeUpdate();
            }
            try (var p = statement(c, """
                    INSERT INTO nguoi_phu_trach_ho_so(id_ho_so,id_tai_khoan,vai_tro_thuc_tap,ngay_bat_dau,trang_thai)
                    VALUES (?,?,'GIANG_VIEN_HUONG_DAN',CURRENT_DATE,'HIEU_LUC')
                    """, dossierId, advisorAccountId)) { p.executeUpdate(); }
            long faculty=scalarLong(c,"SELECT d.id_khoa "+DOSSIER+" WHERE h.id_ho_so=?",dossierId);
            pipeline.save(c,WorkflowPipeline.dossier(dossierId),WorkflowFlow.reassign(this,pipeline.read(c,WorkflowPipeline.dossier(dossierId)),actorAccountId,faculty,advisorAccountId));
            history(c, dossierId, roundId, actorAccountId, "PHAN_CONG_GVHD", "", "DA_PHAN_CONG", "");
        });
    }

    @Override public void assignOrganisation(long actorAccountId, long dossierId, long organisationId)
            throws SQLException, BusinessException {
        transaction(c -> {
            requireDossierManager(c, actorAccountId, dossierId);
            try (var p = statement(c, """
                    SELECT 1 FROM don_vi_thuc_tap WHERE id_don_vi_tt=? AND trang_thai='HOAT_DONG' FOR UPDATE
                    """, organisationId); var r = p.executeQuery()) {
                if (!r.next()) throw new BusinessException("Đơn vị thực tập không tồn tại hoặc đã ngừng hoạt động.");
            }
            long roundId;
            String oldStatus;
            try (var p = statement(c, """
                    SELECT x.id_dot,h.trang_thai FROM ho_so_thuc_tap h
                    JOIN xet_dieu_kien x ON x.id_xet=h.id_xet WHERE h.id_ho_so=? FOR UPDATE
                    """, dossierId); var r = p.executeQuery()) {
                if (!r.next()) throw new BusinessException("Không tìm thấy hồ sơ.");
                roundId = r.getLong(1); oldStatus = r.getString(2);
            }
            if (!oldStatus.equals("CHO_GOI_DON_VI"))
                throw new BusinessException("Chỉ hồ sơ đang chờ hỗ trợ đơn vị mới được xử lý.");
            try (var p = statement(c, "UPDATE ho_so_thuc_tap SET id_don_vi_tt=?,trang_thai='CHO_DUYET' WHERE id_ho_so=?",
                    organisationId, dossierId)) { p.executeUpdate(); }
            history(c, dossierId, roundId, actorAccountId, "BO_SUNG_DON_VI", oldStatus, "CHO_DUYET", "");
        });
    }

    @Override public void receiveDossier(long actorAccountId, long dossierId) throws SQLException, BusinessException {
        transaction(c -> {
            requireRole(c, actorAccountId, "GIAO_VU");
            long roundId;
            try (var p = statement(c, "SELECT d.id_dot,h.trang_thai,d.id_khoa " + DOSSIER
                    + " WHERE h.id_ho_so=? FOR UPDATE", dossierId); var r = p.executeQuery()) {
                if (!r.next()) throw new BusinessException("Không tìm thấy hồ sơ.");
                roundId = r.getLong(1);
                if (!"CHO_TIEP_NHAN".equals(r.getString(2)))
                    throw new BusinessException("Chỉ hồ sơ đã được Trưởng khoa duyệt mới được xác nhận tiếp nhận.");
            }
            try (var p = statement(c, "UPDATE ho_so_thuc_tap SET trang_thai='DA_TIEP_NHAN' WHERE id_ho_so=?", dossierId)) {
                p.executeUpdate();
            }
            history(c, dossierId, roundId, actorAccountId, "TIEP_NHAN_HO_SO", "CHO_TIEP_NHAN", "DA_TIEP_NHAN", "");
            long faculty=scalarLong(c,"SELECT d.id_khoa "+DOSSIER+" WHERE h.id_ho_so=?",dossierId);requireFacultyScope(actorAccountId,faculty);
            var state=pipeline.read(c,WorkflowPipeline.dossier(dossierId));WorkflowPipeline.stage(state,"DA_PHAT_HANH");
            long unit=scalarLong(c,"SELECT id_don_vi_tt FROM ho_so_thuc_tap WHERE id_ho_so=?",dossierId);
            var people=new ArrayList<WorkflowPipeline.Recipient>();
            for(var a:listManagedAccounts())if(a.role().equals("DON_VI_THUC_TAP")&&a.status().equals("HOAT_DONG")&&java.util.Objects.equals(a.internshipUnitId(),unit))people.add(new WorkflowPipeline.Recipient(a.id(),a.fullName(),a.role(),a.facultyId(),a.internshipUnitId()));
            if(people.isEmpty())throw new BusinessException("Chưa có tài khoản đại diện đơn vị nhận hồ sơ.");
            pipeline.save(c,WorkflowPipeline.dossier(dossierId),state.transfer(activeActor(actorAccountId),"CHUYEN_DON_VI",people,"Giáo vụ bàn giao giấy giới thiệu đã phát hành.","",Map.of("stage","CHO_DON_VI_TIEP_NHAN")));
        });
    }

    @Override public List<UnitContactSummary> listUnitContacts(long actorAccountId, long dossierId)
            throws SQLException, BusinessException {
        try (var c = open(); var p = statement(c, """
                SELECT h.id_don_vi_tt,h.trang_thai FROM ho_so_thuc_tap h WHERE h.id_ho_so=?
                """, dossierId); var r = p.executeQuery()) {
            if (!r.next()) throw new BusinessException("Không tìm thấy hồ sơ.");
            if (!"DA_TIEP_NHAN".equals(r.getString(2)))
                throw new BusinessException("Hồ sơ chưa được Phòng Đào tạo chuyển đến đơn vị thực tập.");
            Long unitId = nullableLong(r, 1);
            if (unitId == null) throw new BusinessException("Hồ sơ chưa được gán đơn vị thực tập.");
            requireUnitScope(c, actorAccountId, unitId, "DON_VI_THUC_TAP", "NGUOI_TIEP_NHAN", "NGUOI_QUAN_LY_THUC_TAP");
            return query("""
                    SELECT DISTINCT t.id_tai_khoan,t.ho_ten,v.ma_vai_tro
                    FROM vai_tro_theo_pham_vi v JOIN tai_khoan t ON t.id_tai_khoan=v.id_tai_khoan
                    WHERE v.id_don_vi_tt=? AND t.trang_thai='HOAT_DONG'
                      AND v.ma_vai_tro IN ('NGUOI_QUAN_LY_THUC_TAP','NGUOI_HUONG_DAN')
                    """ + ACTIVE + " ORDER BY t.ho_ten LIMIT 200",
                    x -> new UnitContactSummary(x.getLong(1), x.getString(2), x.getString(3)), unitId);
        }
    }

    @Override public void decideByHostUnit(long actorAccountId, long dossierId, UnitDecisionDraft decision)
            throws SQLException, BusinessException {
        transaction(c -> {
            long roundId;
            long unitId;
            try (var p = statement(c, "SELECT d.id_dot,h.id_don_vi_tt,h.trang_thai " + DOSSIER
                    + " WHERE h.id_ho_so=? FOR UPDATE", dossierId); var r = p.executeQuery()) {
                if (!r.next()) throw new BusinessException("Không tìm thấy hồ sơ.");
                roundId = r.getLong(1);
                unitId = r.getLong(2);
                if (r.wasNull()) throw new BusinessException("Hồ sơ chưa được gán đơn vị thực tập.");
                if (!"DA_TIEP_NHAN".equals(r.getString(3)))
                    throw new BusinessException("Chỉ xử lý hồ sơ đã được Phòng Đào tạo tiếp nhận.");
            }
            requireUnitScope(c, actorAccountId, unitId, "DON_VI_THUC_TAP", "NGUOI_TIEP_NHAN", "NGUOI_QUAN_LY_THUC_TAP");
            if (decision.accepted()) {
                requireUnitAccountRole(c, decision.managerAccountId(), unitId, "NGUOI_QUAN_LY_THUC_TAP");
                requireUnitAccountRole(c, decision.instructorAccountId(), unitId, "NGUOI_HUONG_DAN");
            }
            try (var p = statement(c, """
                    INSERT INTO phan_hoi_don_vi_thuc_tap
                      (id_ho_so,id_don_vi_tt,id_nguoi_phan_hoi,ket_qua,id_nguoi_quan_ly,id_nguoi_huong_dan,
                       ngay_bat_dau,ngay_ket_thuc,dia_diem,quy_dinh,ly_do,thoi_gian_phan_hoi)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?,CURRENT_TIMESTAMP)
                    """, dossierId, unitId, actorAccountId, decision.accepted() ? "CHAP_NHAN" : "TU_CHOI",
                    decision.accepted() ? decision.managerAccountId() : null,
                    decision.accepted() ? decision.instructorAccountId() : null,
                    decision.accepted() ? decision.startDate() : null, decision.accepted() ? decision.endDate() : null,
                    decision.accepted() ? decision.location() : "", decision.accepted() ? decision.rules() : "", decision.reason())) {
                p.executeUpdate();
            }
            if (decision.accepted()) {
                try (var p = statement(c, """
                        UPDATE nguoi_phu_trach_ho_so SET trang_thai='KET_THUC',ngay_ket_thuc=CURRENT_DATE
                        WHERE id_ho_so=? AND vai_tro_thuc_tap IN ('NGUOI_QUAN_LY_THUC_TAP','NGUOI_HUONG_DAN')
                          AND trang_thai='HIEU_LUC'
                        """, dossierId)) { p.executeUpdate(); }
                try (var p = statement(c, """
                        UPDATE ho_so_thuc_tap SET trang_thai='DANG_THUC_TAP',ngay_tiep_nhan=CURRENT_DATE,
                          ngay_bat_dau_thuc_te=?,ngay_ket_thuc_thuc_te=? WHERE id_ho_so=?
                        """, decision.startDate(), decision.endDate(), dossierId)) { p.executeUpdate(); }
                try (var p = statement(c, """
                        INSERT INTO nguoi_phu_trach_ho_so(id_ho_so,id_tai_khoan,vai_tro_thuc_tap,ngay_bat_dau,trang_thai)
                        VALUES (?,?,'NGUOI_QUAN_LY_THUC_TAP',?,'HIEU_LUC'),(?,?,'NGUOI_HUONG_DAN',?,'HIEU_LUC')
                        """, dossierId, decision.managerAccountId(), decision.startDate(),
                        dossierId, decision.instructorAccountId(), decision.startDate())) { p.executeUpdate(); }
                history(c, dossierId, roundId, actorAccountId, "DON_VI_CHAP_NHAN", "DA_TIEP_NHAN", "DANG_THUC_TAP",
                        "Địa điểm: " + decision.location() + "; Quy định: " + decision.rules());
                var manager=activeActor(decision.managerAccountId());var instructor=activeActor(decision.instructorAccountId());
                var people=List.of(new WorkflowPipeline.Recipient(manager.id(),manager.fullName(),manager.role(),manager.facultyId(),manager.internshipUnitId()),new WorkflowPipeline.Recipient(instructor.id(),instructor.fullName(),instructor.role(),instructor.facultyId(),instructor.internshipUnitId()));
                var state=pipeline.read(c,WorkflowPipeline.dossier(dossierId));
                pipeline.save(c,WorkflowPipeline.dossier(dossierId),state.transfer(activeActor(actorAccountId),"DON_VI_CHAP_NHAN",people,decision.reason(),decision.location(),Map.of("stage","DANG_THUC_TAP","hostManager",""+manager.id(),"hostInstructor",""+instructor.id(),"hostStart",decision.startDate().toString(),"hostEnd",decision.endDate().toString())));
            } else {
                try (var p = statement(c, "UPDATE ho_so_thuc_tap SET id_don_vi_tt=NULL,trang_thai='CHO_GOI_DON_VI' WHERE id_ho_so=?", dossierId)) {
                    p.executeUpdate();
                }
                history(c, dossierId, roundId, actorAccountId, "DON_VI_TU_CHOI", "DA_TIEP_NHAN", "CHO_GOI_DON_VI", decision.reason());
                long faculty=scalarLong(c,"SELECT d.id_khoa "+DOSSIER+" WHERE h.id_ho_so=?",dossierId);
                pipeline.save(c,WorkflowPipeline.dossier(dossierId),WorkflowFlow.move(this,pipeline.read(c,WorkflowPipeline.dossier(dossierId)),actorAccountId,"DON_VI_TU_CHOI","TRUONG_KHOA",faculty,null,decision.reason(),"",Map.of("stage","GIAO_VU_VONG_1","DAO_TAO","","CTSV","","unitChecklist","false","specialistReviewed","false")));
            }
        });
    }

    private static void requireUnitScope(Connection c, long accountId, long unitId, String... roles)
            throws SQLException, BusinessException {
        String marks = String.join(",", java.util.Collections.nCopies(roles.length, "?"));
        try (var p = c.prepareStatement("""
                SELECT 1 FROM vai_tro_theo_pham_vi v JOIN tai_khoan t ON t.id_tai_khoan=v.id_tai_khoan
                WHERE v.id_tai_khoan=? AND v.id_don_vi_tt=? AND t.trang_thai='HOAT_DONG'
                  AND v.ma_vai_tro IN (%s) AND v.hieu_luc_tu<=CURRENT_DATE
                  AND (v.hieu_luc_den IS NULL OR v.hieu_luc_den>=CURRENT_DATE) LIMIT 1
                """.formatted(marks))) {
            p.setLong(1, accountId); p.setLong(2, unitId);
            for (int i = 0; i < roles.length; i++) p.setString(i + 3, roles[i]);
            try (var r = p.executeQuery()) {
                if (!r.next()) throw new BusinessException("Tài khoản không thuộc đơn vị thực tập của hồ sơ này.");
            }
        }
    }

    private static void requireUnitAccountRole(Connection c, Long accountId, long unitId, String role)
            throws SQLException, BusinessException {
        if (accountId == null) throw new BusinessException("Chưa chọn người phụ trách.");
        try (var p = statement(c, """
                SELECT 1 FROM vai_tro_theo_pham_vi v JOIN tai_khoan t ON t.id_tai_khoan=v.id_tai_khoan
                WHERE v.id_tai_khoan=? AND v.id_don_vi_tt=? AND v.ma_vai_tro=? AND t.trang_thai='HOAT_DONG'
                  AND v.hieu_luc_tu<=CURRENT_DATE AND (v.hieu_luc_den IS NULL OR v.hieu_luc_den>=CURRENT_DATE) LIMIT 1
                """, accountId, unitId, role); var r = p.executeQuery()) {
            if (!r.next()) throw new BusinessException("Người được chọn không có vai trò phù hợp trong đơn vị này.");
        }
    }

    @Override public List<DossierVerification> listDossierVerifications(long actorAccountId, long dossierId)
            throws SQLException, BusinessException {
        if (listWorkflowDossiers(actorAccountId).stream().noneMatch(item -> item.id() == dossierId))
            throw new BusinessException("Hồ sơ không thuộc phạm vi tài khoản này.");
        return query("""
                SELECT v.id_xac_minh,v.ma_don_vi_xac_minh,v.ket_qua,v.nhan_xet,v.minh_chung,
                       t.ho_ten,v.thoi_gian
                FROM xet_duyet_ho_so_thuc_tap v JOIN tai_khoan t ON t.id_tai_khoan=v.id_nguoi_xac_nhan
                WHERE v.id_ho_so=? ORDER BY v.id_xac_minh
                """, r -> new DossierVerification(r.getLong(1), r.getString(2), r.getString(3),
                r.getString(4), r.getString(5), r.getString(6), r.getTimestamp(7).toLocalDateTime()), dossierId);
    }

    @Override public void verifyDossier(long actorAccountId, long dossierId, String domain, VerificationDraft verification)
            throws SQLException, BusinessException {
        transaction(c -> {
            String role = "CTSV".equals(domain) ? "NHAN_VIEN_CTSV" : "NHAN_VIEN_DAO_TAO";
            String deputyRole = "CTSV".equals(domain) ? "PHO_PHONG_CTSV" : "PHO_PHONG_DAO_TAO";
            if ("DAO_TAO".equals(domain)) requireRole(c, actorAccountId, role, deputyRole);
            else if ("CTSV".equals(domain)) requireRole(c, actorAccountId, role, deputyRole);
            else throw new BusinessException("Đơn vị xác minh không hợp lệ.");
            try (var p = statement(c, "SELECT trang_thai FROM ho_so_thuc_tap WHERE id_ho_so=? FOR UPDATE", dossierId);
                 var r = p.executeQuery()) {
                if (!r.next()) throw new BusinessException("Không tìm thấy hồ sơ.");
                if (!"CHO_DUYET".equals(r.getString(1))) throw new BusinessException("Chỉ xác minh hồ sơ đang trong vòng tiếp nhận và kiểm tra.");
            }
            long faculty=scalarLong(c,"SELECT d.id_khoa "+DOSSIER+" WHERE h.id_ho_so=?",dossierId);
            long owner=scalarLong(c,"SELECT s.id_tai_khoan "+DOSSIER+" WHERE h.id_ho_so=?",dossierId);
            WorkflowEvidence.require(this,c,WorkflowPipeline.dossier(dossierId),verification.evidence());
            var next=WorkflowFlow.verified(this,pipeline.read(c,WorkflowPipeline.dossier(dossierId)),actorAccountId,faculty,owner,domain,verification);
            try (var p = statement(c, """
                    INSERT INTO xet_duyet_ho_so_thuc_tap
                      (id_ho_so,ma_don_vi_xac_minh,ket_qua,nhan_xet,minh_chung,id_nguoi_xac_nhan,thoi_gian)
                    VALUES (?,?,?,?,?,?,CURRENT_TIMESTAMP)
                    """, dossierId, domain, next.get(domain),
                    verification.reason(), verification.evidence(), actorAccountId)) { p.executeUpdate(); }
            long roundId = scalarLong(c, "SELECT x.id_dot FROM ho_so_thuc_tap h JOIN xet_dieu_kien x ON x.id_xet=h.id_xet WHERE h.id_ho_so=?", dossierId);
            history(c, dossierId, roundId, actorAccountId, "XAC_MINH_" + domain,
                    verification.passed() ? "CHO_DUYET" : "CAN_BO_SUNG", verification.passed() ? "DAT" : "CAN_BO_SUNG",
                    verification.reason() + (verification.evidence().isBlank() ? "" : " | Minh chứng: " + verification.evidence()));
            pipeline.save(c,WorkflowPipeline.dossier(dossierId),next);
        });
    }

    @Override public void supplementDossier(long actorAccountId, long dossierId, String position, String description, String evidence)
            throws SQLException, BusinessException {
        transaction(c -> {
            long roundId;
            try (var p = statement(c, """
                    SELECT x.id_dot,h.trang_thai FROM ho_so_thuc_tap h
                    JOIN xet_dieu_kien x ON x.id_xet=h.id_xet
                    JOIN sinh_vien s ON s.id_sinh_vien=x.id_sinh_vien
                    WHERE h.id_ho_so=? AND s.id_tai_khoan=? FOR UPDATE
                    """, dossierId, actorAccountId); var r = p.executeQuery()) {
                if (!r.next()) throw new BusinessException("Hồ sơ không thuộc sinh viên đang đăng nhập.");
                roundId = r.getLong(1);
                if (!"CHO_DUYET".equals(r.getString(2))) throw new BusinessException("Hồ sơ không ở bước chờ bổ sung.");
            }
            var process=pipeline.read(c,WorkflowPipeline.dossier(dossierId));WorkflowPipeline.stage(process,"CHO_BO_SUNG");
            if(!process.get("deadline").isBlank()&&java.time.LocalDate.parse(process.get("deadline")).isBefore(java.time.LocalDate.now()))throw new BusinessException("Đã hết hạn bổ sung; cần Giáo vụ gia hạn.");
            try (var p = statement(c, "UPDATE ho_so_thuc_tap SET vi_tri_cong_viec=?,mo_ta_cong_viec=? WHERE id_ho_so=?",
                    position, description, dossierId)) { p.executeUpdate(); }
            try (var p = statement(c, """
                    INSERT INTO xet_duyet_ho_so_thuc_tap
                      (id_ho_so,ma_don_vi_xac_minh,ket_qua,nhan_xet,minh_chung,id_nguoi_xac_nhan,thoi_gian)
                    VALUES (?,'SINH_VIEN','NOP_LAI','',?,?,CURRENT_TIMESTAMP)
                    """, dossierId, evidence, actorAccountId)) { p.executeUpdate(); }
            history(c, dossierId, roundId, actorAccountId, "BO_SUNG_HO_SO", "CAN_BO_SUNG", "CHO_DUYET", evidence);
            long faculty=scalarLong(c,"SELECT d.id_khoa "+DOSSIER+" WHERE h.id_ho_so=?",dossierId);
            pipeline.save(c,WorkflowPipeline.dossier(dossierId),WorkflowFlow.move(this,process,actorAccountId,"BO_SUNG_HO_SO","GIAO_VU",faculty,null,"Sinh viên nộp lại hồ sơ.",evidence,Map.of("stage","GIAO_VU_VONG_1","DAO_TAO","","CTSV","","unitChecklist","false","specialistReviewed","false")));
        });
    }

    private static long latestSubmissionMarker(Connection c, long dossierId) throws SQLException {
        return scalarLong(c, "SELECT COALESCE(MAX(id_xac_minh),0) FROM xet_duyet_ho_so_thuc_tap WHERE id_ho_so=? AND ma_don_vi_xac_minh='SINH_VIEN'", dossierId);
    }

    private static boolean hasCurrentSupplementRequest(Connection c, long dossierId, long marker) throws SQLException {
        try (var p = statement(c, """
                SELECT 1 FROM xet_duyet_ho_so_thuc_tap v
                WHERE v.id_ho_so=? AND v.ma_don_vi_xac_minh IN ('DAO_TAO','CTSV') AND v.ket_qua='CAN_BO_SUNG'
                  AND v.id_xac_minh>? AND v.id_xac_minh=(
                    SELECT MAX(last_check.id_xac_minh) FROM xet_duyet_ho_so_thuc_tap last_check
                    WHERE last_check.id_ho_so=v.id_ho_so AND last_check.ma_don_vi_xac_minh=v.ma_don_vi_xac_minh
                      AND last_check.id_xac_minh>?) LIMIT 1
                """, dossierId, marker, marker); var r = p.executeQuery()) { return r.next(); }
    }

    private static boolean hasBothCurrentVerifications(Connection c, long dossierId) throws SQLException {
        long marker = latestSubmissionMarker(c, dossierId);
        return scalarLong(c, """
                SELECT COUNT(*) FROM (
                  SELECT latest.ma_don_vi_xac_minh,latest.id_xac_minh FROM xet_duyet_ho_so_thuc_tap latest
                  WHERE latest.id_ho_so=? AND latest.ma_don_vi_xac_minh IN ('DAO_TAO','CTSV')
                    AND latest.id_xac_minh>? AND latest.id_xac_minh=(
                      SELECT MAX(v.id_xac_minh) FROM xet_duyet_ho_so_thuc_tap v
                      WHERE v.id_ho_so=latest.id_ho_so AND v.ma_don_vi_xac_minh=latest.ma_don_vi_xac_minh
                        AND v.id_xac_minh>?) AND latest.ket_qua='DAT'
                ) current_checks
                """, dossierId, marker, marker) == 2;
    }

    private static void requireRole(Connection c, long accountId, String... roles) throws SQLException, BusinessException {
        String marks = String.join(",", java.util.Collections.nCopies(roles.length, "?"));
        try (var p = c.prepareStatement("""
                SELECT 1 FROM vai_tro_theo_pham_vi v JOIN tai_khoan t ON t.id_tai_khoan=v.id_tai_khoan
                WHERE v.id_tai_khoan=? AND t.trang_thai='HOAT_DONG' AND v.ma_vai_tro IN (%s)
                  AND v.hieu_luc_tu<=CURRENT_DATE AND (v.hieu_luc_den IS NULL OR v.hieu_luc_den>=CURRENT_DATE)
                LIMIT 1
                """.formatted(marks))) {
            p.setLong(1, accountId);
            for (int i = 0; i < roles.length; i++) p.setString(i + 2, roles[i]);
            try (var r = p.executeQuery()) {
                if (!r.next()) throw new BusinessException("Bạn không có quyền thực hiện thao tác này.");
            }
        }
    }

    private static void requireDossierManager(Connection c, long accountId, long dossierId)
            throws SQLException, BusinessException {
        try {
            requireRole(c, accountId, "NHAN_VIEN_DAO_TAO", "PHO_PHONG_DAO_TAO", "QUAN_TRI");
            return;
        } catch (BusinessException ignored) {
            // A faculty head may manage dossiers only inside their active department scope.
        }
        try (var p = statement(c, """
                SELECT d.id_khoa FROM ho_so_thuc_tap h JOIN xet_dieu_kien x ON x.id_xet=h.id_xet
                JOIN ke_hoach_va_dot_thuc_tap d ON d.id_dot=x.id_dot WHERE h.id_ho_so=? FOR UPDATE
                """, dossierId); var r = p.executeQuery()) {
            if (!r.next()) throw new BusinessException("Không tìm thấy hồ sơ.");
            requireDepartmentRole(c, accountId, r.getLong(1), "TRUONG_KHOA", "GIAO_VU");
        }
    }

    private static void requireDepartmentRole(Connection c, long accountId, long departmentId, String... roles)
            throws SQLException, BusinessException {
        try {
            requireRole(c, accountId, "QUAN_TRI");
            return;
        } catch (BusinessException ignored) {
            // Continue with the role and department pair check.
        }
        String marks = String.join(",", java.util.Collections.nCopies(roles.length, "?"));
        try (var p = c.prepareStatement("""
                SELECT 1 FROM vai_tro_theo_pham_vi v JOIN tai_khoan t ON t.id_tai_khoan=v.id_tai_khoan
                WHERE v.id_tai_khoan=? AND t.trang_thai='HOAT_DONG' AND v.id_don_vi=?
                  AND v.ma_vai_tro IN (%s) AND v.hieu_luc_tu<=CURRENT_DATE
                  AND (v.hieu_luc_den IS NULL OR v.hieu_luc_den>=CURRENT_DATE) LIMIT 1
                """.formatted(marks))) {
            p.setLong(1, accountId); p.setLong(2, departmentId);
            for (int i = 0; i < roles.length; i++) p.setString(i + 3, roles[i]);
            try (var r = p.executeQuery()) {
                if (!r.next()) throw new BusinessException("Bạn không có quyền xử lý đợt thuộc Khoa này.");
            }
        }
    }

    @Override public void submit(long accountId, long roundId, long organisationId, String position, String description)
            throws SQLException, BusinessException {
        transaction(c -> {
            long reviewId;
            try (var p = statement(c, """
                SELECT x.id_xet FROM xet_dieu_kien x JOIN sinh_vien s ON s.id_sinh_vien=x.id_sinh_vien
                JOIN ke_hoach_va_dot_thuc_tap d ON d.id_dot=x.id_dot
                WHERE s.id_tai_khoan=? AND d.id_dot=? AND d.id_khoa=s.id_khoa
                  AND x.ket_luan='DAT' AND d.trang_thai='MO_DANG_KY'
                  AND CURRENT_TIMESTAMP BETWEEN d.mo_dang_ky AND d.dong_dang_ky
                FOR UPDATE
                """, accountId, roundId); var r = p.executeQuery()) {
                if (!r.next()) throw new BusinessException("Đợt đóng hoặc sinh viên chưa đủ điều kiện.");
                reviewId = r.getLong(1);
            }
            long student=scalarLong(c,"SELECT id_sinh_vien FROM sinh_vien WHERE id_tai_khoan=?",accountId);
            WorkflowFlow.requireQualified(this,student);
            if (organisationId > 0) {
                try (var p = statement(c, """
                    SELECT 1 FROM don_vi_thuc_tap WHERE id_don_vi_tt=? AND trang_thai='HOAT_DONG' FOR UPDATE
                    """, organisationId); var r = p.executeQuery()) {
                    if (!r.next()) throw new BusinessException("Đơn vị không hợp lệ.");
                }
            }
            String status = organisationId == 0 ? "CHO_GOI_DON_VI" : "CHO_DUYET";
            long id;
            try (var p = c.prepareStatement("""
                INSERT INTO ho_so_thuc_tap (id_xet,id_don_vi_tt,vi_tri_cong_viec,mo_ta_cong_viec,
                    trang_thai,ly_do_ngoai_le,ngay_nop) VALUES (?,?,?,?,?,'',CURRENT_TIMESTAMP)
                """, Statement.RETURN_GENERATED_KEYS)) {
                p.setLong(1, reviewId);
                if (organisationId == 0) p.setNull(2, Types.BIGINT); else p.setLong(2, organisationId);
                p.setString(3, position); p.setString(4, description); p.setString(5, status);
                try {
                    p.executeUpdate();
                } catch (SQLIntegrityConstraintViolationException e) {
                    if (e.getErrorCode() == 1062) throw new BusinessException("Đã có hồ sơ trong đợt.");
                    throw e;
                }
                try (var keys = p.getGeneratedKeys()) {
                    if (!keys.next()) throw new SQLException("Không đọc được mã hồ sơ.");
                    id = keys.getLong(1);
                }
            }
            history(c, id, roundId, accountId, "NOP_HO_SO", "", status, "");
            try (var p = statement(c, """
                    INSERT INTO xet_duyet_ho_so_thuc_tap
                      (id_ho_so,ma_don_vi_xac_minh,ket_qua,nhan_xet,minh_chung,id_nguoi_xac_nhan,thoi_gian)
                    VALUES (?,'SINH_VIEN','NOP_LAI','','Nộp hồ sơ lần đầu',?,CURRENT_TIMESTAMP)
                    """, id, accountId)) { p.executeUpdate(); }
            long faculty=scalarLong(c,"SELECT id_khoa FROM ke_hoach_va_dot_thuc_tap WHERE id_dot=?",roundId);
            pipeline.save(c,WorkflowPipeline.dossier(id),WorkflowFlow.submitted(this,accountId,faculty,description));
        });
    }

    @Override public void reviewDossier(long accountId, long dossierId, String comment)
            throws SQLException, BusinessException {
        transaction(c -> {
            long roundId;
            long departmentId;
            try (var p = statement(c, "SELECT d.id_dot,d.id_khoa,h.trang_thai " + DOSSIER
                    + " WHERE h.id_ho_so=? FOR UPDATE", dossierId); var r = p.executeQuery()) {
                if (!r.next()) throw new BusinessException("Không tìm thấy hồ sơ.");
                roundId = r.getLong(1);
                departmentId = r.getLong(2);
                if (!"CHO_DUYET".equals(r.getString(3)))
                    throw new BusinessException("Chỉ rà soát hồ sơ đang chờ Khoa duyệt.");
            }
            if (!hasBothCurrentVerifications(c, dossierId))
                throw new BusinessException("Phòng Đào tạo và CTSV phải hoàn tất hai xác minh độc lập trước khi Phó khoa rà soát.");
            try (var p = statement(c, """
                    SELECT 1 FROM vai_tro_theo_pham_vi v JOIN tai_khoan t ON t.id_tai_khoan=v.id_tai_khoan
                    WHERE v.id_tai_khoan=? AND v.id_don_vi=? AND v.ma_vai_tro='PHO_KHOA'
                      AND t.trang_thai='HOAT_DONG' AND v.hieu_luc_tu<=CURRENT_DATE
                      AND (v.hieu_luc_den IS NULL OR v.hieu_luc_den>=CURRENT_DATE)
                    LIMIT 1
                    """, accountId, departmentId); var r = p.executeQuery()) {
                if (!r.next()) throw new BusinessException("Phó khoa chỉ được rà soát hồ sơ trong Khoa được phân công.");
            }
            history(c, dossierId, roundId, accountId, "RA_SOAT_DUYET_HO_SO", "CHO_DUYET", "CHO_DUYET", comment);
            pipeline.save(c,WorkflowPipeline.dossier(dossierId),WorkflowFlow.specialist(this,pipeline.read(c,WorkflowPipeline.dossier(dossierId)),accountId,departmentId,comment));
        });
    }

    @Override public void decide(long accountId, long dossierId, boolean approve, String reason)
            throws SQLException, BusinessException {
        transaction(c -> {
            long roundId;
            long departmentId;
            try (var p = statement(c, "SELECT d.id_dot,h.trang_thai,d.id_khoa " + DOSSIER
                    + " WHERE h.id_ho_so=? AND " + HEAD_SCOPE + " FOR UPDATE", dossierId, accountId);
                 var r = p.executeQuery()) {
                if (!r.next()) throw new BusinessException("Hồ sơ không thuộc phạm vi duyệt.");
                if (!"CHO_DUYET".equals(r.getString(2)))
                    throw new BusinessException("Hồ sơ chưa ở trạng thái chờ duyệt.");
                roundId = r.getLong(1);
                departmentId = r.getLong(3);
            }
            if (!hasDeputyDeanDossierReview(c, dossierId, roundId, departmentId))
                throw new BusinessException("Phó khoa phải ghi ý kiến rà soát chuyên môn trước khi Trưởng khoa ra quyết định.");
            if (!hasBothCurrentVerifications(c, dossierId))
                throw new BusinessException("Phòng Đào tạo và CTSV phải xác minh đạt hồ sơ trước khi Trưởng khoa ra quyết định.");
            String status = approve ? "CHO_TIEP_NHAN" : "TU_CHOI";
            try (var p = statement(c, "UPDATE ho_so_thuc_tap SET trang_thai=?,ly_do_ngoai_le=? WHERE id_ho_so=?",
                    status, approve ? "" : reason, dossierId)) {
                p.executeUpdate();
            }
            history(c, dossierId, roundId, accountId, approve ? "PHE_DUYET" : "TU_CHOI", "CHO_DUYET", status, reason);
            long owner=scalarLong(c,"SELECT s.id_tai_khoan "+DOSSIER+" WHERE h.id_ho_so=?",dossierId);
            pipeline.save(c,WorkflowPipeline.dossier(dossierId),WorkflowFlow.decided(this,pipeline.read(c,WorkflowPipeline.dossier(dossierId)),accountId,departmentId,owner,approve,reason));
        });
    }

    private boolean hasDeputyDeanDossierReview(Connection c, long dossierId, long roundId, long departmentId)
            throws SQLException {
        try (var p = statement(c, """
                SELECT 1 FROM lich_su_xu_ly l
                JOIN vai_tro_theo_pham_vi v ON v.id_tai_khoan=l.id_nguoi_xu_ly
                WHERE l.id_ho_so=? AND l.id_dot=? AND l.buoc_xu_ly='HO_SO'
                  AND l.hanh_dong='RA_SOAT_DUYET_HO_SO' AND v.ma_vai_tro='PHO_KHOA' AND v.id_don_vi=?
                  AND v.hieu_luc_tu<=DATE(l.thoi_gian)
                  AND (v.hieu_luc_den IS NULL OR v.hieu_luc_den>=DATE(l.thoi_gian))
                LIMIT 1
                """, dossierId, roundId, departmentId); var r = p.executeQuery()) {
            return r.next();
        }
    }

    private static void history(Connection c, long id, long round, long by, String action, String oldStatus,
                                String newStatus, String reason) throws SQLException {
        try (var p = statement(c, """
            INSERT INTO lich_su_xu_ly
              (id_ho_so,id_dot,id_nguoi_xu_ly,buoc_xu_ly,hanh_dong,trang_thai_cu,trang_thai_moi,
               du_lieu_truoc,du_lieu_sau,ly_do,thoi_gian)
            VALUES (?,?,?,'HO_SO',?,?,?,JSON_OBJECT('trang_thai',?),JSON_OBJECT('trang_thai',?),?,CURRENT_TIMESTAMP)
            """, id, round, by, action, oldStatus, newStatus, oldStatus, newStatus, reason)) {
            p.executeUpdate();
        }
    }

    private void transaction(Transaction work) throws SQLException, BusinessException {
        try (var c = open()) {
            c.setAutoCommit(false);
            try {
                work.apply(c);
                c.commit();
            } catch (SQLException | BusinessException | RuntimeException e) {
                try { c.rollback(); } catch (SQLException rollback) { e.addSuppressed(rollback); }
                throw e;
            }
        }
    }

    private static boolean duplicate(SQLException error) {
        return error instanceof SQLIntegrityConstraintViolationException || error.getErrorCode()==1062;
    }
}
