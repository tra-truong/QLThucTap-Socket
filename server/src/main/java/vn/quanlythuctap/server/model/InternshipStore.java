package vn.quanlythuctap.server.model;

import java.sql.SQLException;
import vn.quanlythuctap.api.BusinessException;
import vn.quanlythuctap.api.AppTypes.*;

public interface InternshipStore {
    record Account(long id, String name, String hash, String role, boolean student, boolean facultyHead) {}

    Account byUsername(String username) throws SQLException;
    Account byId(long id) throws SQLException;
    Round[] rounds(long accountId) throws SQLException;
    Organisation[] organisations() throws SQLException;
    Dossier[] dossiers(long accountId) throws SQLException;
    void submit(long accountId, long roundId, long organisationId, String position, String description)
            throws SQLException, BusinessException;
    void decide(long accountId, long dossierId, boolean approve, String reason)
            throws SQLException, BusinessException;
}
