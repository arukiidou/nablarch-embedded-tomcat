package com.example.app.action;

import com.example.app.form.UserForm;
import jakarta.validation.Valid;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.util.Map;

/** Bean Validation の確認用リソース。{@code @Valid} により JaxRsBeanValidationHandler が Form を検証する。 */
@Path("/users")
public class UserAction {

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Valid
    public Map<String, String> register(UserForm form) {
        return Map.of("name", form.getName(), "email", form.getEmail());
    }
}
