package vn.quanlythuctap.server.model;

import java.time.LocalDate;
import java.util.List;
import vn.quanlythuctap.api.DocumentTypes.Draft;
import vn.quanlythuctap.api.AppTypes.Session;

/** Standalone demo fixtures execute the same guarded transitions as the web workflow. */
public final class DemoWorkflowScenario {
    private DemoWorkflowScenario() {}
    public static long approve(DemoStore store,long student,long advisor) throws Exception {
        store.submit(student,1,1,"Thực tập phần mềm","Hồ sơ trình diễn luồng thực tập");
        long id=store.listWorkflowDossiers(student).get(0).id();
        review(store,id,advisor);store.decide(14,id,true,"Đồng ý đi thực tập");return id;
    }
    public static void review(DemoStore store,long id,long advisor)throws Exception {
        store.assignAdvisor(23,id,advisor);
        var flow=new WorkflowProcessService(store,store.documents(),null);
        flow.process(23,id,new WorkflowPipeline.Command("KIEM_TRA_VONG_1","Kiểm tra hồ sơ mẫu","Minh chứng mẫu",null,null,List.of("DON_DANG_KY","MINH_CHUNG")));
        var evidence=new WorkflowEvidence(store,new WorkflowProcessService(store,store.documents(),null));
        String ref="asset:"+evidence.upload(12,"ho-so",id,"hoc-vu.txt","HOC_VU","Minh chứng học vụ".getBytes(java.nio.charset.StandardCharsets.UTF_8)).id();
        store.verifyDossier(12,id,"DAO_TAO",new WorkflowStore.VerificationDraft(true,"Đạt học vụ",ref));
        store.verifyDossier(13,id,"CTSV",new WorkflowStore.VerificationDraft(true,"Đạt CTSV",ref));
        store.verifyDossier(25,id,"DAO_TAO",new WorkflowStore.VerificationDraft(true,"Phó phòng duyệt",ref));store.verifyDossier(26,id,"CTSV",new WorkflowStore.VerificationDraft(true,"Phó phòng duyệt",ref));
        flow.process(23,id,new WorkflowPipeline.Command("KIEM_TRA_VONG_2","Đối chiếu đơn vị mẫu","Thông tin đơn vị",null,null,List.of("DON_VI","VI_TRI","MO_TA","THOI_GIAN","NGUOI_HUONG_DAN","DIEU_KIEN")));
        store.reviewDossier(18,id,"Phù hợp chuyên môn");
    }
    public static long practicing(DemoStore store,long student,long advisor) throws Exception {
        long id=approve(store,student,advisor);issue(store,id);
        store.receiveDossier(23,id);
        store.decideByHostUnit(19,id,new WorkflowStore.UnitDecisionDraft(true,"Đồng ý tiếp nhận",21L,22L,LocalDate.now(),LocalDate.now().plusMonths(2),"Đơn vị mẫu","Tuân thủ nội quy"));return id;
    }
    public static void issue(DemoStore store,long id)throws Exception {var docs=new DocumentService(store,store.documents());
        docs.create(session(23,"GIAO_VU"),id,new Draft("GIAY_GIOI_THIEU","Giấy giới thiệu mẫu","","Giới thiệu sinh viên đến đơn vị thực tập","","Đơn vị mẫu"));
        docs.act(session(23,"GIAO_VU"),id,"GIAY_GIOI_THIEU",1,"SUBMIT","");
        docs.act(session(14,"TRUONG_KHOA"),id,"GIAY_GIOI_THIEU",1,"SIGN","");
        docs.act(session(24,"HANH_CHINH"),id,"GIAY_GIOI_THIEU",1,"CHECK_ADMIN","THAM_QUYEN,THE_THUC,SO_VAN_BAN,PHU_LUC,DANH_SACH,HIEU_LUC");
        docs.act(session(24,"HANH_CHINH"),id,"GIAY_GIOI_THIEU",1,"STAMP","");
        docs.act(session(24,"HANH_CHINH"),id,"GIAY_GIOI_THIEU",1,"ISSUE","");
    }
    public static void outline(DemoStore store,long id,long student)throws Exception {var docs=new DocumentService(store,store.documents());docs.create(session(student,"SINH_VIEN"),id,new Draft("DE_CUONG","Đề cương mẫu","Mục tiêu mẫu","Công việc và kế hoạch mẫu","Sản phẩm mẫu",""));docs.act(session(student,"SINH_VIEN"),id,"DE_CUONG",1,"SUBMIT","");for(var actor:List.of(session(student,"SINH_VIEN"),session(13,"NHAN_VIEN_CTSV"),session(22,"NGUOI_HUONG_DAN")))docs.act(actor,id,"DE_CUONG",1,"SIGN","");}
    public static void changeAdvisor(DemoStore store,long id,long advisor)throws Exception {var process=new WorkflowProcessService(store,store.documents(),null);var extensions=new WorkflowExtensions(store,process);extensions.dossier(23,id,new WorkflowPipeline.Command("DE_NGHI_DIEU_CHINH","Đề nghị đổi GVHD","","DOI_GVHD",null,List.of()));extensions.dossier(18,id,new WorkflowPipeline.Command("THAM_DINH_DIEU_CHINH","Phó khoa thẩm định","",null,null,List.of()));extensions.dossier(14,id,new WorkflowPipeline.Command("PHE_DUYET_DIEU_CHINH","Trưởng khoa phê duyệt","",null,null,List.of(),java.util.Map.of("advisorId",""+advisor)));}
    private static Session session(long id,String role) { return new Session("demo-fixture",id,"Tài khoản mẫu",role,false,false); }
}
