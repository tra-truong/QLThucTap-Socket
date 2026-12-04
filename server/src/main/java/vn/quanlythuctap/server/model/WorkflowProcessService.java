package vn.quanlythuctap.server.model;

import java.sql.SQLException;
import java.time.*;
import java.util.*;

import vn.quanlythuctap.api.BusinessException;
import vn.quanlythuctap.server.model.WorkflowPipeline.*;
import vn.quanlythuctap.server.model.WorkflowStore.*;
import vn.quanlythuctap.server.theodoi.TrackingStore;


public final class WorkflowProcessService {
    public record Candidate(StudentSummary student,State process) {}
    public record Case(DossierItem dossier,long facultyId,String facultyName,String major,State process) {}
    public record Report(List<Case> dossiers,Map<String,Long> byStage,long total,long eligible,long inProgress,long completed,long overdue,
                         TrackingStore.ProgressReport tracking,Map<String,Long> metrics,List<Risk> risks,Map<String,Long> byMajor) {}
    public record Risk(long dossierId,String studentCode,String studentName,String type,String message) {}
    private final WorkflowStore store;
    private final DocumentRepository documents;
    private final TrackingStore tracking;
    public WorkflowProcessService(WorkflowStore store,DocumentRepository documents,TrackingStore tracking){this.store=store;this.documents=documents;this.tracking=tracking;}
    public Object contacts(long actor,long id)throws SQLException,BusinessException{
        var item=cases(actor).stream().filter(c->c.dossier().id()==id).findFirst().orElseThrow(()->new BusinessException("Hồ sơ ngoài phạm vi."));
        return store.listManagedAccounts().stream().filter(a->a.status().equals("HOAT_DONG")&&Objects.equals(a.internshipUnitId(),item.dossier().organisationId())&&Set.of("NGUOI_QUAN_LY_THUC_TAP","NGUOI_HUONG_DAN").contains(a.role())).map(a->new UserSummary(a.id(),a.fullName(),a.role())).toList();
    }
    public void checkWorkDone(long actor,long id)throws SQLException,BusinessException{
        var schedules=tracking.listSchedules(actor,id).stream().filter(s->!s.status().equals("HUY")).toList();var logs=tracking.listLogsAndAttendance(actor,id).logs();
        if(schedules.isEmpty()||schedules.stream().anyMatch(s->!s.status().equals("HOAN_THANH"))||logs.isEmpty()||logs.stream().anyMatch(l->l.confirmedById()==null))throw new BusinessException("Lịch biểu và nhật ký phải hoàn thành, xác nhận trước khi tổng hợp.");
    }
    public List<PlanRound> rounds(long actor)throws SQLException{return store.listPlanRounds(actor);}
    public TrackingStore.EvaluationBundle evaluations(long actor,long id)throws SQLException,BusinessException{return tracking.getEvaluationBundle(actor,id);}
    public WorkflowPipeline storePipeline(){return store.pipeline();}
    public State registrationDraft(long actor,Command command)throws SQLException,BusinessException{
        WorkflowFlow.role(store.activeActor(actor),"SINH_VIEN");var student=store.listStudents(0).stream().filter(s->s.accountId()==actor).findFirst().orElseThrow(()->new BusinessException("Không tìm thấy sinh viên."));
        if(command==null)return store.pipeline().read(WorkflowPipeline.student(student.studentId()));
        for(var e:command.data().entrySet())if(!Set.of("roundId","organisationId","position","description","advisorAccountId").contains(e.getKey())||e.getValue().length()>4000)throw new BusinessException("Nội dung nháp không hợp lệ.");
        return store.pipeline().change(WorkflowPipeline.student(student.studentId()),(c,old)->{var values=new HashMap<String,String>();command.data().forEach((k,v)->values.put("draft."+k,v));values.put("draft.status","NHAP");return old.transfer(store.activeActor(actor),"LUU_NHAP_DANG_KY",List.of(new Recipient(actor,student.fullName(),"SINH_VIEN",student.departmentId(),null)),"Lưu nháp, chưa nộp xét duyệt","",values);});
    }
    public List<Candidate> candidates(long actorId)throws SQLException,BusinessException {
        var actor=store.activeActor(actorId);WorkflowFlow.role(actor,"GIAO_VU","PHO_KHOA","TRUONG_KHOA","NHAN_VIEN_DAO_TAO","PHO_PHONG_DAO_TAO","NHAN_VIEN_CTSV","PHO_PHONG_CTSV","BAN_GIAM_HIEU","QUAN_TRI");
        var result=new ArrayList<Candidate>();
        for(var student:store.listStudents(0)) {
            if(Set.of("GIAO_VU","PHO_KHOA","TRUONG_KHOA").contains(actor.role())&&!Objects.equals(actor.facultyId(),student.departmentId()))continue;
            result.add(new Candidate(student,store.pipeline().read(WorkflowPipeline.student(student.studentId()))));
        }
        return List.copyOf(result);
    }
    public State preliminary(long actorId,long studentId,Command command)throws SQLException,BusinessException {
        WorkflowFlow.validate(command);var actor=store.activeActor(actorId);
        var student=store.listStudents(0).stream().filter(s->s.studentId()==studentId).findFirst().orElseThrow(()->new BusinessException("Sinh viên không tồn tại hoặc không đang học."));
        return store.pipeline().change(WorkflowPipeline.student(studentId),(c,old)->{
            String targetRole="NHAN_VIEN_DAO_TAO";Long faculty=null,targetStudent=null;var data=new HashMap<String,String>();
            switch(command.action()) {
                case "DE_XUAT" -> {
                    WorkflowFlow.role(actor,"NHAN_VIEN_DAO_TAO","NHAN_VIEN_CTSV");
                    data.put("stage","XET_SO_BO");data.put("proposed","true");data.put("DAO_TAO","");data.put("CTSV","");data.put("transferred","false");WorkflowFlow.applyTaskDeadline(data,command);
                    var people=new ArrayList<>(WorkflowFlow.recipients(store,"NHAN_VIEN_DAO_TAO",null,null));people.addAll(WorkflowFlow.recipients(store,"NHAN_VIEN_CTSV",null,null));
                    return old.transfer(actor,command.action(),people,command.note(),command.evidence(),data);
                }
                case "SO_BO_DAO_TAO","SO_BO_CTSV" -> {
                    boolean academic=command.action().equals("SO_BO_DAO_TAO");String domain=academic?"DAO_TAO":"CTSV";
                    WorkflowFlow.role(actor,academic?"NHAN_VIEN_DAO_TAO":"NHAN_VIEN_CTSV",academic?"PHO_PHONG_DAO_TAO":"PHO_PHONG_CTSV");
                    if(!old.yes("proposed"))throw new BusinessException("Nhà trường chưa đề xuất sinh viên.");
                    if(!Set.of("DAT","CAN_BO_SUNG","KHONG_DAT","CHO_NGOAI_LE").contains(command.result()==null?"":command.result()))throw new BusinessException("Chọn kết luận xét sơ bộ hợp lệ.");
                    if(command.evidence()==null||command.evidence().isBlank())throw new BusinessException("Cần tiêu chí, dữ liệu đối chiếu và nguồn minh chứng xét sơ bộ.");
                    WorkflowEvidence.require(store,c,WorkflowPipeline.student(studentId),command.evidence());
                    boolean deputy=actor.role().startsWith("PHO_PHONG_");
                    String outcome=command.result();if(outcome.equals("DAT")){if(deputy){if(!old.get(domain).equals("CHO_PHE_DUYET_PHONG"))throw new BusinessException("Nhân viên phải kiểm tra trước Phó phòng duyệt.");}else outcome="CHO_PHE_DUYET_PHONG";}
                    data.put(domain,outcome);data.put("transferred","false");
                    String other=academic?old.get("CTSV"):old.get("DAO_TAO");
                    data.put("stage",command.result().equals("DAT")&&other.equals("DAT")?"DU_DIEU_KIEN_SO_BO":command.result().equals("KHONG_DAT")?"KHONG_DU_DIEU_KIEN":command.result().equals("CHO_NGOAI_LE")?"CHO_XU_LY_NGOAI_LE":"XET_SO_BO");
                    if(outcome.equals("CHO_PHE_DUYET_PHONG")){targetRole=academic?"PHO_PHONG_DAO_TAO":"PHO_PHONG_CTSV";}
                    else if(command.result().equals("CHO_NGOAI_LE")){targetRole=academic?"PHO_PHONG_DAO_TAO":"PHO_PHONG_CTSV";data.put("exceptionDomain",domain);}
                    else if(command.result().equals("KHONG_DAT")||command.result().equals("CAN_BO_SUNG")){targetRole="SINH_VIEN";targetStudent=student.accountId();}
                    else if(!other.equals("DAT"))targetRole=academic?"NHAN_VIEN_CTSV":"NHAN_VIEN_DAO_TAO";
                }
                case "XU_LY_NGOAI_LE_SO_BO" -> {
                    WorkflowPipeline.stage(old,"CHO_XU_LY_NGOAI_LE");WorkflowFlow.role(actor,old.get("exceptionDomain").equals("DAO_TAO")?"PHO_PHONG_DAO_TAO":"PHO_PHONG_CTSV");
                    if(!Set.of("KIEM_TRA_LAI","KHONG_DAT").contains(command.result()==null?"":command.result()))throw new BusinessException("Chọn kiểm tra lại hoặc không đạt.");
                    data.put("stage",command.result().equals("KHONG_DAT")?"KHONG_DU_DIEU_KIEN":"XET_SO_BO");data.put(old.get("exceptionDomain"),command.result().equals("KHONG_DAT")?"KHONG_DAT":"");
                    if(command.result().equals("KHONG_DAT")){targetRole="SINH_VIEN";targetStudent=student.accountId();}
                    else targetRole=old.get("exceptionDomain").equals("DAO_TAO")?"NHAN_VIEN_DAO_TAO":"NHAN_VIEN_CTSV";
                }
                case "BAN_GIAO_KHOA" -> {
                    WorkflowFlow.role(actor,"NHAN_VIEN_DAO_TAO","PHO_PHONG_DAO_TAO");
                    if(!old.get("DAO_TAO").equals("DAT")||!old.get("CTSV").equals("DAT"))throw new BusinessException("Phải có đủ xác nhận đạt học vụ và CTSV trước khi chuyển Khoa.");
                    data.put("transferred","true");data.put("stage","DA_BAN_GIAO_KHOA");data.put("transferredAt",LocalDateTime.now().toString());targetRole="GIAO_VU";faculty=student.departmentId();
                }
                default -> throw new BusinessException("Thao tác xét sơ bộ không hợp lệ.");
            }
            WorkflowFlow.applyTaskDeadline(data,command);return WorkflowFlow.move(store,old,actorId,command.action(),targetRole,faculty,targetStudent,command.note(),command.evidence(),data);
        });
    }
    public List<Case> cases(long actorId)throws SQLException,BusinessException {
        var profiles=store.listStudentProfiles("",null);var departments=store.listDepartments();var result=new ArrayList<Case>();
        for(var d:store.listWorkflowDossiers(actorId)) {
            var profile=profiles.stream().filter(s->s.accountId()==d.studentAccountId()).findFirst().orElse(null);long faculty=profile==null?0:profile.facultyId();
            String name=departments.stream().filter(u->u.id()==faculty).map(DepartmentSummary::name).findFirst().orElse("");
            result.add(new Case(d,faculty,name,profile==null?"":profile.major(),store.pipeline().read(WorkflowPipeline.dossier(d.id()))));
        }
        return List.copyOf(result);
    }
    public State process(long actorId,long dossierId,Command command)throws SQLException,BusinessException {
        var item=cases(actorId).stream().filter(c->c.dossier().id()==dossierId).findFirst().orElseThrow(()->new BusinessException("Hồ sơ nằm ngoài phạm vi quyền."));
        if(command!=null&&"TRA_HO_SO_CUOI_KY".equals(command.action())) {
            WorkflowFlow.validate(command);WorkflowFlow.role(store.activeActor(actorId),"GIAO_VU");store.requireFacultyScope(actorId,item.facultyId());
            var bundle=tracking.getEvaluationBundle(actorId,dossierId);
            if(bundle.result()==null||!bundle.result().status().equals("CHO_PHE_DUYET_KHOA"))throw new BusinessException("Chỉ trả lại bộ hồ sơ đang chờ Khoa kiểm tra, thẩm định.");
            return store.pipeline().change(WorkflowPipeline.dossier(dossierId),(c,old)->{var values=new HashMap<String,String>(Map.of("confirmation","","managerSummary","","finalChecklistFor","","specialistFinalFor","","finalReport","","stage","CHO_BO_SUNG_CUOI_KY"));WorkflowFlow.applyTaskDeadline(values,command);return WorkflowFlow.move(store,old,actorId,command.action(),"SINH_VIEN",null,item.dossier().studentAccountId(),command.note(),command.evidence(),values);});
        }
        return store.pipeline().change(WorkflowPipeline.dossier(dossierId),(c,old)->{
            if(old.get("stage").isBlank()){
                if(!Set.of("CHO_DUYET","CHO_GOI_DON_VI").contains(item.dossier().status()))throw new BusinessException("Hồ sơ cũ đã qua tiếp nhận; không thể mở lại vòng đăng ký bằng thao tác này.");
                old=new State(Map.of("stage","GIAO_VU_VONG_1"),old.transfers());
            }
            return WorkflowFlow.clerk(store,old,actorId,item.dossier(),item.facultyId(),command);
        });
    }
    public State finalReport(long actorId,long dossierId,Command command)throws SQLException,BusinessException {
        WorkflowFlow.validate(command);var actor=store.activeActor(actorId);WorkflowFlow.role(actor,"SINH_VIEN");
        var item=cases(actorId).stream().filter(c->c.dossier().id()==dossierId&&c.dossier().studentAccountId()==actorId).findFirst().orElseThrow(()->new BusinessException("Không phải hồ sơ của sinh viên đang đăng nhập."));
        if(!Set.of("DANG_THUC_TAP","HOAN_THANH").contains(item.dossier().status()))throw new BusinessException("Chỉ nộp báo cáo đối với hồ sơ đã thực tập.");
        if(command.evidence()==null||command.evidence().isBlank())throw new BusinessException("Cần tham chiếu báo cáo cuối kỳ và minh chứng.");
        return store.pipeline().change(WorkflowPipeline.dossier(dossierId),(c,old)->{
            WorkflowEvidence.require(store,c,WorkflowPipeline.dossier(dossierId),command.evidence());
            if(!old.get("finalChecklistFor").isBlank())throw new BusinessException("Hồ sơ cuối kỳ đã được Giáo vụ kiểm tra; cần trả lại trước khi thay báo cáo.");
            var values=new HashMap<String,String>();values.put("finalReport",command.evidence());values.put("stage",old.get("stage").equals("CHO_BO_SUNG_CUOI_KY")?"DANG_THUC_TAP":old.get("stage"));WorkflowFlow.applyTaskDeadline(values,command);return WorkflowFlow.move(store,old,actorId,"NOP_BAO_CAO_CUOI_KY","GIAO_VU",item.facultyId(),null,command.note(),command.evidence(),values);
        });
    }
    public State finalChecklist(long actorId,long dossierId,Command command)throws SQLException,BusinessException {
        WorkflowFlow.validate(command);var actor=store.activeActor(actorId);WorkflowFlow.role(actor,"GIAO_VU");
        var item=cases(actorId).stream().filter(c->c.dossier().id()==dossierId).findFirst().orElseThrow(()->new BusinessException("Hồ sơ ngoài phạm vi Khoa."));store.requireFacultyScope(actorId,item.facultyId());
        WorkflowFlow.checklist(command,"BAO_CAO","NHAT_KY","PHIEU_NHAN_XET","PHIEU_DIEM","XAC_NHAN_DON_VI","DE_CUONG");
        String outlineSnapshot=WorkflowIntegrity.outline(store,dossierId);
        String confirmation=store.pipeline().read(WorkflowPipeline.dossier(dossierId)).get("confirmation");
        var bundle=tracking.getEvaluationBundle(actorId,dossierId);var logs=tracking.listLogsAndAttendance(actorId,dossierId);var schedules=tracking.listSchedules(actorId,dossierId);
        if(bundle.result()==null||!bundle.result().status().equals("CHO_PHE_DUYET_KHOA"))throw new BusinessException("Đơn vị phải xác nhận hoàn thành trước khi Giáo vụ kiểm tra bộ hồ sơ.");
        if(logs.logs().isEmpty()||logs.logs().stream().anyMatch(l->l.confirmedById()==null))throw new BusinessException("Nhật ký chưa được xác nhận đầy đủ.");
        var activeSchedules=schedules.stream().filter(s->!s.status().equals("HUY")).toList();if(activeSchedules.isEmpty()||activeSchedules.stream().anyMatch(s->!s.status().equals("HOAN_THANH")))throw new BusinessException("Lịch biểu chưa hoàn thành.");
        if(bundle.commentSheets().stream().noneMatch(s->s.status().equals("DA_XAC_NHAN"))||bundle.scoreSheets().stream().noneMatch(s->s.status().equals("DA_XAC_NHAN")))throw new BusinessException("Thiếu hai phiếu riêng đã được đơn vị xác nhận.");
        var outline=documents.read(dossierId).stream().filter(v->v.type().equals("DE_CUONG")).max(Comparator.comparingInt(v->v.revision()));
        if(outline.isEmpty()||!outline.get().status().equals("DA_KY"))throw new BusinessException("Đề cương mới nhất chưa đủ ba chữ ký.");
        return store.pipeline().change(WorkflowPipeline.dossier(dossierId),(c,old)->{
            WorkflowEvidence.require(store,c,WorkflowPipeline.dossier(dossierId),old.get("finalReport"));
            if(old.get("finalReport").isBlank())throw new BusinessException("Sinh viên chưa nộp báo cáo cuối kỳ.");
            if(old.get("confirmation").isBlank())throw new BusinessException("Lần xác nhận đơn vị cũ cần được đối soát lại.");
            if(!old.get("confirmation").equals(confirmation))throw new BusinessException("Đơn vị vừa xác nhận lại; tải lại hồ sơ trước khi lưu checklist.");
            var values=new HashMap<String,String>();values.put("finalChecklistFor",old.get("confirmation"));values.put("finalOutline",outlineSnapshot);values.put("finalChecklist",String.join(",",command.checklist()));values.put("stage","CHO_PHO_KHOA_KET_QUA");WorkflowFlow.applyTaskDeadline(values,command);return WorkflowFlow.move(store,old,actorId,"GIAO_VU_KIEM_TRA_CUOI_KY","PHO_KHOA",item.facultyId(),null,command.note(),command.evidence(),values);
        });
    }
    public Report report(long actorId,Long facultyId,Long roundId,Long unitId)throws SQLException,BusinessException{return report(actorId,facultyId,roundId,unitId,null);}
    public Report report(long actorId,Long facultyId,Long roundId,Long unitId,String major)throws SQLException,BusinessException {
        WorkflowFlow.role(store.activeActor(actorId),"BAN_GIAM_HIEU","TRUONG_KHOA","PHO_KHOA","GIAO_VU","NHAN_VIEN_DAO_TAO","PHO_PHONG_DAO_TAO","NHAN_VIEN_CTSV","PHO_PHONG_CTSV","QUAN_TRI");
        var cases=cases(actorId).stream().filter(c->facultyId==null||c.facultyId()==facultyId).filter(c->roundId==null||c.dossier().roundId()==roundId).filter(c->unitId==null||Objects.equals(c.dossier().organisationId(),unitId)).filter(c->major==null||major.isBlank()||c.major().equals(major)).toList();
        var counts=new LinkedHashMap<String,Long>();long overdue=0;
        for(var item:cases){String stage=item.process().get("stage");if(stage.isBlank())stage=item.dossier().status();counts.merge(stage,1L,Long::sum);String deadline=item.process().get("deadline");String taskDeadline=item.process().get("taskDeadline");if((!deadline.isBlank()&&LocalDate.parse(deadline).isBefore(LocalDate.now())&&item.process().get("stage").equals("CHO_BO_SUNG"))||(!taskDeadline.isBlank()&&LocalDate.parse(taskDeadline).isBefore(LocalDate.now())))overdue++;}
        var profiles=store.listStudentProfiles("",null);var eligibleIds=new HashSet<Long>();
        if(roundId!=null)for(var e:store.listEligibility(roundId))if(e.conclusion().equals("DAT"))eligibleIds.add(e.studentId());
        long qualified=candidates(actorId).stream().filter(x->facultyId==null||x.student().departmentId()==facultyId).filter(x->major==null||major.isBlank()||profiles.stream().anyMatch(p->p.id()==x.student().studentId()&&p.major().equals(major))).filter(x->roundId==null?x.process().yes("transferred"):eligibleIds.contains(x.student().studentId())).filter(x->unitId==null||cases.stream().anyMatch(d->d.dossier().studentAccountId()==x.student().accountId())).count();
        var ids=cases.stream().map(c->c.dossier().id()).collect(java.util.stream.Collectors.toSet());
        var items=tracking.getProgressReport(actorId,roundId).items().stream().filter(i->ids.contains(i.dossierId())).toList();
        var progress=new TrackingStore.ProgressReport(items.size(),(int)items.stream().filter(i->i.dossierStatus().equals("DANG_THUC_TAP")).count(),(int)items.stream().filter(i->i.dossierStatus().equals("HOAN_THANH")).count(),(int)items.stream().filter(i->i.overdueSchedules()>0).count(),(int)items.stream().filter(i->i.openIncidentCount()+i.inProgressIncidentCount()>0).count(),(int)items.stream().filter(i->i.hasCommentSheet()&&i.hasScoreSheet()&&i.resultStatus().isBlank()).count(),(int)items.stream().filter(i->i.resultStatus().equals("DA_GHI_NHAN")).count(),items);
        var risks=new ArrayList<Risk>();var majors=new TreeMap<String,Long>();var metrics=new LinkedHashMap<String,Long>();
        metrics.put("approved",cases.stream().filter(x->Set.of("CHO_TIEP_NHAN","DA_TIEP_NHAN","DANG_THUC_TAP","HOAN_THANH").contains(x.dossier().status())).count());
        metrics.put("received",cases.stream().filter(x->Set.of("DANG_THUC_TAP","HOAN_THANH").contains(x.dossier().status())).count());
        metrics.put("ineligible",cases.stream().filter(x->x.process().get("stage").equals("KHONG_DU_DIEU_KIEN")).count());
        metrics.put("passed",items.stream().filter(x->x.resultStatus().equals("DA_GHI_NHAN")&&x.conclusion().equals("DAT")).count());metrics.put("failed",items.stream().filter(x->x.resultStatus().equals("DA_GHI_NHAN")&&x.conclusion().equals("KHONG_DAT")).count());
        for(var x:cases){majors.merge(x.major(),1L,Long::sum);String phase=x.process().get("stage");
            if(x.dossier().status().equals("CHO_GOI_DON_VI")||x.dossier().status().equals("DA_TIEP_NHAN"))risks.add(new Risk(x.dossier().id(),x.dossier().studentCode(),x.dossier().studentName(),"CHUA_TIEP_NHAN","Chưa được đơn vị tiếp nhận"));
            String taskDeadline=x.process().get("taskDeadline");if(!taskDeadline.isBlank()&&!Set.of("DA_CONG_NHAN","DA_DUNG","TU_CHOI").contains(phase)&&LocalDate.parse(taskDeadline).isBefore(LocalDate.now()))risks.add(new Risk(x.dossier().id(),x.dossier().studentCode(),x.dossier().studentName(),"QUA_HAN_XU_LY","Đã quá hạn xử lý theo hạn được giao: "+taskDeadline));
            if(x.process().transfers().stream().anyMatch(t->t.action().equals("DOI_PHU_TRACH")))risks.add(new Risk(x.dossier().id(),x.dossier().studentCode(),x.dossier().studentName(),"DOI_PHU_TRACH","Đã đổi quản lý/người hướng dẫn; đối chiếu phân công mới"));
        }
        for(var x:items){if(x.dossierStatus().equals("DANG_THUC_TAP")){var logView=tracking.listLogsAndAttendance(actorId,x.dossierId());
            if(logView.logs().stream().noneMatch(l->l.checkIn()!=null))risks.add(new Risk(x.dossierId(),x.studentCode(),x.studentName(),"CHUA_CHECK_IN","Chưa có check-in"));
            if(logView.logs().isEmpty())risks.add(new Risk(x.dossierId(),x.studentCode(),x.studentName(),"THIEU_NHAT_KY","Chưa có nhật ký thực tập; cần kiểm tra theo lịch và quy chế"));
            if(x.overdueSchedules()>0)risks.add(new Risk(x.dossierId(),x.studentCode(),x.studentName(),"QUA_HAN_NHAT_KY","Có lịch thực tập quá hạn chưa hoàn thành"));
            for(var incident:tracking.listIncidents(actorId,x.dossierId()))if(!incident.status().equals("DA_XU_LY"))risks.add(new Risk(x.dossierId(),x.studentCode(),x.studentName(),incident.content().contains("[AN_TOAN]")?"AN_TOAN":incident.content().contains("[LECH_CHUYEN_MON]")?"LECH_CHUYEN_MON":"SU_CO",incident.content()));
        }}
        return new Report(cases,Map.copyOf(counts),cases.size(),qualified,cases.stream().filter(c->c.dossier().status().equals("DANG_THUC_TAP")).count(),cases.stream().filter(c->c.dossier().status().equals("HOAN_THANH")).count(),overdue,progress,Map.copyOf(metrics),List.copyOf(risks),Map.copyOf(majors));
    }
}
