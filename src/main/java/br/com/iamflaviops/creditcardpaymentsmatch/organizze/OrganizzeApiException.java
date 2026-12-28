package br.com.iamflaviops.creditcardpaymentsmatch.organizze;

public class OrganizzeApiException extends RuntimeException {

    public OrganizzeApiException(String message) {
        super(message);
    }

    public OrganizzeApiException(String message, Throwable cause) {
        super(message, cause);
    }
}
