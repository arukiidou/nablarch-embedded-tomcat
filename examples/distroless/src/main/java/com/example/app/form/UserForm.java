package com.example.app.form;

import nablarch.core.validation.ee.Length;
import nablarch.core.validation.ee.Required;

/** {@code POST /users} のリクエストボディ。Nablarch 提供のバリデータ（nablarch.core.validation.ee）を使う。 */
public class UserForm {

    @Required
    @Length(max = 10)
    private String name;

    @Required
    @jakarta.validation.constraints.Email
    private String email;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }
}
