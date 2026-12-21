package pt.urbanfix.incidents;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

import feign.FeignException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import pt.urbanfix.shared.FeignProblems;
import pt.urbanfix.shared.InternalAccess;
import pt.urbanfix.shared.IncidentContracts.ReportReceipt;
import pt.urbanfix.shared.IncidentContracts.State;
import pt.urbanfix.shared.IncidentContracts.Submission;
import pt.urbanfix.shared.PhotoContracts.UploadBatch;

@Service
class ReportSubmission {
    private final Incidents incidents;
    private final Reports reports;
    private final IncidentQuery queries;
    private final ReportingClients.Assets assets;
    private final ReportingClients.Photos photos;
    private final InternalAccess internal;
    private final int groupingRadius;
    private final Duration groupingWindow;

    ReportSubmission(Incidents incidents, Reports reports, IncidentQuery queries, ReportingClients.Assets assets,
                     ReportingClients.Photos photos, InternalAccess internal,
                     @Value("${urbanfix.grouping.radius-metres:25}") int groupingRadius,
                     @Value("${urbanfix.grouping.window:PT24H}") Duration groupingWindow) {
        if (groupingRadius < 1 || groupingWindow.isNegative() || groupingWindow.isZero()) {
            throw new IllegalArgumentException("Report grouping requires a positive radius and time window.");
        }
        this.incidents = incidents;
        this.reports = reports;
        this.queries = queries;
        this.assets = assets;
        this.photos = photos;
        this.internal = internal;
        this.groupingRadius = groupingRadius;
        this.groupingWindow = groupingWindow;
    }

    @Transactional
    ReportReceipt submit(UUID citizen, Submission submission) {
        var request = submission.report();
        var key = "submission:" + citizen + ":" + submission.key();
        var fingerprint = fingerprint(submission);
        queries.acquire(key);
        var previous = reports.findByReporterIdAndSubmissionKey(citizen, submission.key()).orElse(null);
        if (previous != null) {
            if (!previous.fingerprint.equals(fingerprint)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "This submission key already belongs to a different report.");
            }
            return new ReportReceipt(previous.id, previous.incidentId);
        }

        try {
            var charger = assets.charger(request.assetId());
            var type = assets.faultTypes(charger.category()).stream()
                    .filter(candidate -> candidate.code().equals(request.faultCode())).findFirst()
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select a fault type for this asset."));
            var batch = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
            var uploaded = photos.save(internal.credential(), new UploadBatch(batch, submission.photos())).photoIds();
            var time = Instant.now();
            queries.acquire("group:" + charger.operatorId() + ":" + charger.category() + ":" + type.code());
            UUID incident = queries.group(charger.operatorId(), charger.category(), type.code(), charger.id(),
                    charger.latitude(), charger.longitude(), groupingRadius, time.minus(groupingWindow));
            boolean first = incident == null;
            if (first) {
                incident = incidents.saveAndFlush(new Incident(charger, request, type.label(), time)).id;
            }

            var report = reports.saveAndFlush(new Report(incident, citizen, submission, batch, fingerprint, time));
            for (int index = 0; index < uploaded.size(); index++) {
                queries.addPhoto(report.id, uploaded.get(index), index);
            }
            if (first) {
                queries.transition(incident, citizen, null, State.NEW, "First report received", time);
            }
            return new ReportReceipt(report.id, incident);
        } catch (FeignException.NotFound notFound) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose an active charger.");
        } catch (FeignException.BadRequest invalidPhotos) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, FeignProblems.detail(invalidPhotos,
                    "Use one to three valid JPEG or PNG photos up to 5 MB each."));
        } catch (FeignException.Conflict conflict) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This submission key already has different photos.");
        } catch (FeignException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Reporting is temporarily unavailable. Retry this submission.");
        }
    }

    private static String fingerprint(Submission submission) {
        try {
            var bytes = MessageDigest.getInstance("SHA-256");
            var digest = MessageDigest.getInstance("SHA-256");
            var request = submission.report();
            for (String field : new String[] {request.assetId().toString(), request.faultCode(),
                    request.comment().strip(), request.severity().name(), request.latitude().stripTrailingZeros().toPlainString(),
                    request.longitude().stripTrailingZeros().toPlainString()}) {
                digest.update(bytes.digest(field.getBytes(StandardCharsets.UTF_8)));
            }
            for (var photo : submission.photos()) {
                digest.update(bytes.digest(photo));
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
