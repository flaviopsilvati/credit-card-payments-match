package br.com.iamflaviops.creditcardpaymentsmatch.organizze;

public record OrganizzeCategory(
    long id,
    String name,
    String kind,
    boolean archived
) {
}
