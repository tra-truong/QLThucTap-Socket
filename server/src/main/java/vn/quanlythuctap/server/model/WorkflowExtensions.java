package vn.quanlythuctap.server.model;

import java.sql.*;
import java.time.*;
import java.util.*;

import vn.quanlythuctap.api.BusinessException;
import vn.quanlythuctap.server.model.WorkflowPipeline.*;
import vn.quanlythuctap.server.model.WorkflowStore.*;

/** Explicit school decisions; changing assignments is never an implicit approval. */

public final class WorkflowExtensions {
    private final WorkflowStore store;
    private final WorkflowProcessService process;
    public WorkflowExtensions(WorkflowStore store,WorkflowProcessService process){this.store=store;this.process=process;}
    public State dossier(long actorId,long id,Command command)throws SQLException,BusinessException {
        WorkflowFlow.validate(command);
        var actor=store.activeActor(actorId);
        var item=process.cases(actorId).stream().filter(c->c.dossier().id()==id).findFirst().orElseThrow(()->new BusinessException("Hồ sơ ngoài phạm vi."));
        store.requireFacultyScope(actorId,item.facultyId());
        return store.pipeline().change(WorkflowPipeline.dossier(id),(c,old)->{
            if(Set.of("DA_CONG_NHAN","DA_DUNG").contains(old.get("stage")))throw new BusinessException("Hồ sơ đã kết thúc, không thể điều chỉnh.");
            var values=new HashMap<String,String>();
            String recipient="GIAO_VU";Long faculty=item.facultyId(),student=null;
            switch(command.action()){
                case "TONG_HOP_DON_VI" -> {
                    WorkflowFlow.role(actor,"NGUOI_QUAN_LY_THUC_TAP");
                    if(!old.get("hostManager").equals(""+actorId))throw new BusinessException("Không phải quản lý được phân công.");
                    WorkflowPipeline.stage(old,"DANG_THUC_TAP");
                    WorkflowEvidence.require(store,c,WorkflowPipeline.dossier(id),command.evidence());
                    process.checkWorkDone(actorId,id);
                    var bundle=process.evaluations(actorId,id);
                    if(bundle.commentSheets().stream().noneMatch(s->Set.of("DA_NOP","DA_XAC_NHAN").contains(s.status()))||bundle.scoreSheets().stream().noneMatch(s->Set.of("DA_NOP","DA_XAC_NHAN").contains(s.status())))throw new BusinessException("Cần đủ hai phiếu do người hướng dẫn đánh giá.");
                    var recipients=store.listManagedAccounts().stream().filter(a->a.role().equals("DON_VI_THUC_TAP")&&a.status().equals("HOAT_DONG")&&Objects.equals(a.internshipUnitId(),item.dossier().organisationId())).map(a->new Recipient(a.id(),a.fullName(),a.role(),a.facultyId(),a.internshipUnitId())).toList();
                    if(recipients.isEmpty())throw new BusinessException("Chưa có đại diện đơn vị nhận tổng hợp.");
                    values.put("managerSummary",command.evidence());values.put("managerOutline",WorkflowIntegrity.outline(store,id));values.put("stage","CHO_DON_VI_XAC_NHAN");WorkflowFlow.applyTaskDeadline(values,command);return old.transfer(actor,command.action(),recipients,command.note(),command.evidence(),values);
                }
                case "TRA_LAI_TONG_HOP" -> {
                    WorkflowFlow.role(actor,"DON_VI_THUC_TAP");
                    if(!old.get("stage").equals("CHO_DON_VI_XAC_NHAN"))throw new BusinessException("Không có tổng hợp chờ đơn vị xác nhận.");
                    values.put("managerSummary","");values.put("stage","DANG_THUC_TAP");recipient="NGUOI_QUAN_LY_THUC_TAP";faculty=null;
                    var manager=store.activeActor(Long.parseLong(old.get("hostManager")));
                    WorkflowFlow.applyTaskDeadline(values,command);return old.transfer(actor,command.action(),List.of(new Recipient(manager.id(),manager.fullName(),manager.role(),manager.facultyId(),manager.internshipUnitId())),command.note(),command.evidence(),values);
                }
                case "DE_NGHI_DIEU_CHINH" -> {
                    WorkflowFlow.role(actor,"SINH_VIEN","NGUOI_QUAN_LY_THUC_TAP","NGUOI_HUONG_DAN","GIANG_VIEN_HUONG_DAN","GIAO_VU");
                    if(old.yes("pendingRequest"))throw new BusinessException("Đã có đề nghị chờ Khoa xử lý.");
                    if(!item.dossier().status().equals("DANG_THUC_TAP")&&!command.result().equals("DOI_DON_VI"))throw new BusinessException("Điều chỉnh quá trình cần hồ sơ đang thực tập.");
                    if(!Set.of("DOI_DON_VI","DOI_GVHD","DOI_PHU_TRACH","GIA_HAN","TAM_DUNG","TIEP_TUC","BIEN_BAN").contains(command.result()))throw new BusinessException("Chọn loại đề nghị hợp lệ.");
                    values.put("pendingRequest","true");values.put("requestType",command.result());values.put("requestNote",command.note());values.put("requestEvidence",command.evidence()==null?"":command.evidence());values.put("requestFrom",old.get("stage"));
                    values.put("stage","CHO_PHO_KHOA_DIEU_CHINH");recipient="PHO_KHOA";
                }
                case "THAM_DINH_DIEU_CHINH" -> {
                    WorkflowFlow.role(actor,"PHO_KHOA");WorkflowPipeline.stage(old,"CHO_PHO_KHOA_DIEU_CHINH");
                    values.put("requestReviewed","true");values.put("stage","CHO_TRUONG_KHOA_DIEU_CHINH");recipient="TRUONG_KHOA";
                }
                case "TU_CHOI_DIEU_CHINH" -> {
                    WorkflowFlow.role(actor,"PHO_KHOA","TRUONG_KHOA");
                    if(!old.yes("pendingRequest"))throw new BusinessException("Không có đề nghị chờ xử lý.");
                    values.put("pendingRequest","false");values.put("requestReviewed","false");values.put("stage",old.get("requestFrom"));recipient="SINH_VIEN";faculty=null;student=item.dossier().studentAccountId();
                }
                case "GIOI_THIEU_DON_VI","GIA_HAN_TIM_DON_VI","DUNG_HO_SO" -> {
                    WorkflowFlow.role(actor,"TRUONG_KHOA");
                    if(!item.dossier().status().equals("CHO_GOI_DON_VI"))throw new BusinessException("Chỉ xử lý hồ sơ chưa tìm được hoặc bị đơn vị từ chối.");
                    if(command.action().equals("GIOI_THIEU_DON_VI")){
                        long unit=positive(command,"organisationId");requireUnit(unit);
                        values.putAll(reset(old));values.put("introducedUnit",""+unit);values.put("stage","GIAO_VU_VONG_1");
                        State next=WorkflowFlow.move(store,old,actorId,command.action(),recipient,faculty,null,command.note(),command.evidence(),values);
                        store.applyChange(c,id,new DossierChange("CHO_DUYET",unit,null,null,null,true));return next;
                    }
                    if(command.action().equals("GIA_HAN_TIM_DON_VI")){values.put("searchDeadline",date(command.deadline()).toString());values.put("stage","CHO_TIM_DON_VI");}
                    else {values.put("stage","DA_DUNG");recipient="SINH_VIEN";faculty=null;student=item.dossier().studentAccountId();}
                }
                case "PHE_DUYET_DIEU_CHINH" -> {
                    WorkflowFlow.role(actor,"TRUONG_KHOA");WorkflowPipeline.stage(old,"CHO_TRUONG_KHOA_DIEU_CHINH");
                    if(!old.yes("pendingRequest")||!old.yes("requestReviewed"))throw new BusinessException("Phó khoa chưa thẩm định đề nghị.");
                    String type=old.get("requestType");values.put("pendingRequest","false");values.put("requestReviewed","false");
                    DossierChange change=null;
                    switch(type){
                        case "DOI_DON_VI" -> {long unit=positive(command,"organisationId");requireUnit(unit);values.putAll(reset(old));values.put("stage","GIAO_VU_VONG_1");change=new DossierChange("CHO_DUYET",unit,null,null,null,true);}
                        case "DOI_GVHD" -> {long advisor=positive(command,"advisorId");if(!store.activeActor(advisor).role().equals("GIANG_VIEN_HUONG_DAN"))throw new BusinessException("GVHD không hợp lệ.");invalidate(values);values.put("stage","DANG_THUC_TAP");change=new DossierChange(null,null,null,null,null,false,advisor);}
                        case "DOI_PHU_TRACH" -> {
                            long manager=positive(command,"managerId"),instructor=positive(command,"instructorId");
                            requireHost(manager,"NGUOI_QUAN_LY_THUC_TAP",item.dossier().organisationId());requireHost(instructor,"NGUOI_HUONG_DAN",item.dossier().organisationId());
                            values.put("hostManager",""+manager);values.put("hostInstructor",""+instructor);invalidate(values);values.put("stage","DANG_THUC_TAP");
                            values.put("outlineInvalidatedAtRevision",""+latestOutlineRevision(id));change=new DossierChange(null,null,manager,instructor,null,false);
                        }
                        case "GIA_HAN" -> {LocalDate end=date(command.deadline());LocalDate previous=LocalDate.parse(old.get("hostEnd"));if(!end.isAfter(previous))throw new BusinessException("Ngày gia hạn phải sau ngày kết thúc hiện tại.");values.put("hostEnd",end.toString());invalidate(values);values.put("stage","DANG_THUC_TAP");change=new DossierChange(null,null,null,null,end,false);}
                        case "TAM_DUNG" -> {values.put("pausedFrom",old.get("requestFrom"));values.put("stage","TAM_DUNG");}
                        case "TIEP_TUC" -> {if(!old.get("requestFrom").equals("TAM_DUNG"))throw new BusinessException("Hồ sơ chưa tạm dừng.");values.put("stage",old.get("pausedFrom").isBlank()?"DANG_THUC_TAP":old.get("pausedFrom"));}
                        case "BIEN_BAN" -> {if(command.evidence()==null||command.evidence().isBlank())throw new BusinessException("Cần biên bản và minh chứng.");values.put("violationRecord",command.evidence());values.put("stage",old.get("requestFrom"));}
                        default -> throw new BusinessException("Loại điều chỉnh không hợp lệ.");
                    }
                    State next=WorkflowFlow.move(store,old,actorId,type,recipient,faculty,null,command.note(),command.evidence(),values);
                    if(change!=null)store.applyChange(c,id,change);return next;
                }
                case "CHI_DAO_BGH" -> {WorkflowFlow.role(actor,"BAN_GIAM_HIEU");values.put("schoolDirection",command.note());values.put("schoolDirectionDeadline",date(command.deadline()).toString());recipient="TRUONG_KHOA";}
                default -> throw new BusinessException("Thao tác điều chỉnh không hợp lệ.");
            }
            WorkflowFlow.applyTaskDeadline(values,command);State next=WorkflowFlow.move(store,old,actorId,command.action(),recipient,faculty,student,command.note(),command.evidence(),values);
            if(command.action().equals("DUNG_HO_SO"))store.applyChange(c,id,new DossierChange("HUY",null,null,null,null,false));
            return next;
        });
    }
    public State round(long actorId,long roundId,Command command)throws SQLException,BusinessException{
        WorkflowFlow.validate(command);var actor=store.activeActor(actorId);
        var round=store.listPlanRounds(actorId).stream().filter(r->r.id()==roundId).findFirst().orElseThrow(()->new BusinessException("Đợt ngoài phạm vi."));
        store.requireFacultyScope(actorId,round.departmentId());
        return store.pipeline().change(WorkflowPipeline.round(roundId),(c,old)->{
            String target="GIAO_VU";Long faculty=round.departmentId();var values=new HashMap<String,String>();
            switch(command.action()){
                case "CAU_HINH_KE_HOACH" -> {WorkflowFlow.role(actor,"GIAO_VU");if(!round.status().equals("NHAP"))throw new BusinessException("Chỉ cấu hình kế hoạch nháp.");values.put("requiresBGH",Boolean.toString("true".equals(command.data().get("requiresBGH"))));values.put("viceReviewed","false");values.put("schoolApproved","false");values.put("stage","CHO_PHO_KHOA_KE_HOACH");target="PHO_KHOA";}
                case "THAM_DINH_KE_HOACH" -> {WorkflowFlow.role(actor,"PHO_KHOA");if(!Set.of("NHAP","CHO_PHE_DUYET").contains(round.status()))throw new BusinessException("Kế hoạch không còn chờ thẩm định.");values.put("viceReviewed","true");values.put("planSnapshot",round.name()+"|"+round.startDate()+"|"+round.endDate()+"|"+round.opensAt()+"|"+round.closesAt());values.put("stage","CHO_TRUONG_KHOA_KE_HOACH");target="TRUONG_KHOA";}
                case "TRINH_BGH" -> {WorkflowFlow.role(actor,"GIAO_VU","TRUONG_KHOA");if(!round.status().equals("DA_PHE_DUYET")||!old.yes("requiresBGH"))throw new BusinessException("Chỉ trình kế hoạch Khoa đã duyệt và yêu cầu cấp trường.");values.put("stage","CHO_BGH_PHE_DUYET");target="BAN_GIAM_HIEU";faculty=null;}
                case "BGH_PHE_DUYET","BGH_TRA_LAI" -> {WorkflowFlow.role(actor,"BAN_GIAM_HIEU");WorkflowPipeline.stage(old,"CHO_BGH_PHE_DUYET");values.put("schoolApproved",Boolean.toString(command.action().equals("BGH_PHE_DUYET")));values.put("stage",command.action().equals("BGH_PHE_DUYET")?"DA_DUYET_CAP_TRUONG":"BGH_TRA_LAI");}
                case "KHAC_PHUC_KE_HOACH" -> {WorkflowFlow.role(actor,"GIAO_VU");WorkflowPipeline.stage(old,"BGH_TRA_LAI");if(command.evidence()==null||command.evidence().isBlank())throw new BusinessException("Cần hồ sơ khắc phục.");values.put("stage","CHO_BGH_PHE_DUYET");target="BAN_GIAM_HIEU";faculty=null;}
                default -> throw new BusinessException("Thao tác kế hoạch không hợp lệ.");
            }
            WorkflowFlow.applyTaskDeadline(values,command);return WorkflowFlow.move(store,old,actorId,command.action(),target,faculty,null,command.note(),command.evidence(),values);
        });
    }
    public static void roundGuard(WorkflowStore store,Connection c,long id,String next)throws SQLException,BusinessException{
        var old=store.pipeline().read(c,WorkflowPipeline.round(id));
        if(next.equals("DA_PHE_DUYET")&&!old.yes("viceReviewed"))throw new BusinessException("Phó khoa phải rà soát kế hoạch trước Trưởng khoa.");
        if(next.equals("MO_DANG_KY")&&old.yes("requiresBGH")&&!old.yes("schoolApproved"))throw new BusinessException("Kế hoạch chưa được BGH phê duyệt.");
    }
    public static void roundAudit(WorkflowStore store,Connection c,long id,long actor,long faculty,String status)throws SQLException,BusinessException {
        var old=store.pipeline().read(c,WorkflowPipeline.round(id));String role=status.equals("NHAP")?"PHO_KHOA":status.equals("CHO_PHE_DUYET")?"TRUONG_KHOA":"GIAO_VU";
        store.pipeline().save(c,WorkflowPipeline.round(id),WorkflowFlow.move(store,old,actor,"KE_HOACH_"+status,role,faculty,null,"Kế hoạch #"+id+" chuyển "+status,"round:"+id+"/"+(old.transfers().size()+1),Map.of("stage",status)));
    }
    private void requireUnit(long id)throws SQLException,BusinessException{if(store.listManagedOrganisations().stream().noneMatch(u->u.id()==id&&u.status().equals("HOAT_DONG")))throw new BusinessException("Đơn vị không hoạt động.");}
    private void requireHost(long id,String role,Long unit)throws SQLException,BusinessException{var actor=store.activeActor(id);if(!actor.role().equals(role)||!Objects.equals(actor.internshipUnitId(),unit))throw new BusinessException("Người được phân công sai vai trò hoặc đơn vị.");}
    private int latestOutlineRevision(long id)throws SQLException{return store.documents().read(id).stream().filter(v->v.type().equals("DE_CUONG")).mapToInt(v->v.revision()).max().orElse(0);}
    private Map<String,String> reset(State old){var v=new HashMap<String,String>();invalidate(v);v.put("DAO_TAO","");v.put("CTSV","");v.put("unitChecklist","false");v.put("specialistReviewed","false");v.put("hostManager","");v.put("hostInstructor","");return v;}
    private static void invalidate(Map<String,String> values){values.put("managerSummary","");values.put("confirmation","");values.put("finalChecklistFor","");values.put("specialistFinalFor","");values.put("finalOutline","");}
    private static long positive(Command command,String key)throws BusinessException{try{long id=Long.parseLong(command.data().get(key));if(id>0)return id;}catch(Exception ignored){}throw new BusinessException("Cần chọn "+key+" hợp lệ.");}
    private static LocalDate date(String text)throws BusinessException{try{var date=LocalDate.parse(text);if(!date.isBefore(LocalDate.now()))return date;}catch(Exception ignored){}throw new BusinessException("Cần thời hạn hợp lệ từ hôm nay.");}
}
