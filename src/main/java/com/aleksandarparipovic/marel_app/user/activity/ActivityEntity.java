package com.aleksandarparipovic.marel_app.user.activity;

/**
 * What a feed event is ABOUT — the thing the reader clicks through to.
 *
 * <p>Each carries the Serbian noun the sentence names it with and that noun's
 * grammatical gender, because the feed speaks in passive participles
 * ("Kreiran proizvodni nalog", "Arhivirana operacija", "Uneto odsustvo"): it
 * never has to guess the gender of the PERSON who acted, only of the thing.
 */
public enum ActivityEntity {
    PRODUCTION_ORDER("proizvodni nalog", Gender.M, "kreiran"),
    SAMPLE_ORDER("nalog uzoraka", Gender.M, "kreiran"),
    SCOPE_REQUEST("zahtev za razradu", Gender.M, "poslat"),
    TIME_REQUEST("zahtev za vreme izrade", Gender.M, "poslat"),
    MANUFACTURING_TIME("vreme izrade", Gender.N, "unet"),
    PRODUCT("proizvod", Gender.M, "kreiran"),
    PRODUCT_TYPE("tip proizvoda", Gender.M, "kreiran"),
    PRODUCT_FAMILY("porodica proizvoda", Gender.F, "kreiran"),
    OPERATION("operacija", Gender.F, "kreiran"),
    CUSTOMER("kupac", Gender.M, "dodat"),
    EMPLOYEE("radnik", Gender.M, "dodat"),
    KARTON("karton", Gender.M, "otvoren"),
    SHIFT("smena", Gender.F, "unet"),
    LEAVE("odsustvo", Gender.N, "unet"),
    PAYROLL_RUN("obračun", Gender.M, "pokrenut"),
    PAYROLL_ITEM("obračun radnika", Gender.M, "kreiran"),
    SETTING("parametar", Gender.M, "dodat"),
    CALENDAR_DAY("dan u kalendaru", Gender.M, "podešen"),
    DEPARTMENT("sektor", Gender.M, "dodat"),
    SHIFT_TYPE("smena u šifarniku", Gender.F, "dodat"),
    WORK_CATEGORY("kategorija rada", Gender.F, "dodat"),
    WORK_CATEGORY_MAPPING_TYPE("vrsta pravila kategorija", Gender.F, "dodat"),
    BONUS_CATEGORY("kategorija bonusa", Gender.F, "dodat"),
    MONTHLY_BONUS_RULE("pravilo mesečnog bonusa", Gender.N, "dodat"),
    COMPENSATION_SCHEME("tip obračuna", Gender.M, "dodat"),
    PAYROLL_CATEGORY("kategorija stavke obračuna", Gender.F, "dodat"),
    PAYROLL_SECTION("odeljak obračuna", Gender.M, "dodat"),
    TIME_ADJUSTMENT_CATEGORY("kategorija korekcije vremena", Gender.F, "dodat"),
    PAYROLL_VALUE_DEFINITION("vrednost za obračun", Gender.F, "dodat"),
    PAYROLL_CHANGE_REQUEST("zahtev za izmenu obračuna", Gender.M, "poslat"),
    PAYROLL_ACCESS("pristup obračunu", Gender.M, "podešen"),
    PERFORMANCE_MARK("ocena", Gender.F, "dodat"),
    ROLE("uloga", Gender.F, "dodat"),
    USER_ACCOUNT("korisnički nalog", Gender.M, "kreiran"),
    REGISTRATION("zahtev za registraciju", Gender.M, "poslat"),
    MAILING_LIST("mailing lista", Gender.F, "kreiran"),
    ADMIN_SCHEDULE("termin u rasporedu administracije", Gender.M, "unet"),
    MONTHLY_SCRAP("mesečni škart", Gender.M, "unet"),
    DISPLAY_NAME("naziv po ulozi", Gender.M, "dodat"),
    VARIANT_ATTRIBUTE("atribut varijante", Gender.M, "dodat"),
    /** Any table the first round does not translate: "Izmenjen zapis · Sektori". */
    RECORD("zapis", Gender.M, "dodat");

    public enum Gender { M, F, N }

    private final String noun;
    private final Gender gender;
    private final String createdVerb;

    ActivityEntity(String noun, Gender gender, String createdVerb) {
        this.noun = noun;
        this.gender = gender;
        this.createdVerb = createdVerb;
    }

    public String noun() {
        return noun;
    }

    public Gender gender() {
        return gender;
    }

    /** The masculine participle for "came into being": kreiran, dodat, unet… */
    public String createdVerb() {
        return createdVerb;
    }

    /** "kreiran" → kreiran / kreirana / kreirano, agreeing with this noun. */
    public String agree(String masculineParticiple) {
        return switch (gender) {
            case M -> masculineParticiple;
            case F -> masculineParticiple + "a";
            case N -> masculineParticiple + "o";
        };
    }
}
