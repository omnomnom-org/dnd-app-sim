package org.omnomnom.dnd.sim.adapter.in.web.simulate;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A number of a request that has to be whole. The field takes any value, so that one that is none is named beside the
 * request's other errors instead of being rounded or read from a text. {@code 5.0} is a whole number.
 */
@Documented
@Target({ElementType.FIELD, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = WholeNumber.Check.class)
@interface WholeNumber {

    long min() default Long.MIN_VALUE;

    long max() default Long.MAX_VALUE;

    String message() default "must be a whole number";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    final class Check implements ConstraintValidator<WholeNumber, Object> {

        private long min;
        private long max;

        @Override
        public void initialize(WholeNumber bounds) {
            min = bounds.min();
            max = bounds.max();
        }

        @Override
        public boolean isValid(Object value, ConstraintValidatorContext context) {
            if (value == null) {
                return true;
            }
            if (!(value instanceof Number number) || number.doubleValue() != Math.rint(number.doubleValue())) {
                return false;
            }
            if (number.doubleValue() >= min && number.doubleValue() <= max) {
                return true;
            }
            context.disableDefaultConstraintViolation();
            context.buildConstraintViolationWithTemplate("must be between " + min + " and " + max).addConstraintViolation();
            return false;
        }

        /** The int a validated value stands for; one past the ints stays past every bound and does not wrap round. */
        static Integer intOf(Object value) {
            return value == null ? null : (int) ((Number) value).doubleValue();
        }
    }
}
