package io.api.management.service.audit;

import io.api.management.service.Entity.Organization;

public final class AuditContext {

    private static final ThreadLocal<Data> HOLDER = new ThreadLocal<Data>();

    private AuditContext() {
    }

    public static void init() {
        HOLDER.set(new Data());
    }

    public static void set(Organization organization, String resourceId) {
        Data data = HOLDER.get();
        if(data != null) {
            data.organization = organization;
            data.resourceId = resourceId;
        }
    }

    public static void setAction(String action) {
        Data data = HOLDER.get();
        if(data != null) {
            data.action = action;
        }
    }

    public static void setDetails(String details) {
        Data data = HOLDER.get();
        if(data != null) {
            data.details = details;
        }
    }

    public static Data get() {
        return HOLDER.get();
    }

    public static void clear() {
        HOLDER.remove();
    }

    public static final class Data {
        public Organization organization;
        public String resourceId;
        public String action;
        public String details;
    }
}
