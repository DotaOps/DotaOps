import { AuthLayout } from "@/components/auth/auth-layout";
import { LoginForm } from "@/components/auth/login-form";

export default async function LoginPage({
  searchParams
}: Readonly<{
  searchParams: Promise<{ emailConfirmation?: string; next?: string | string[]; steamLogin?: string; steamLogout?: string }>;
}>) {
  const { emailConfirmation, next, steamLogin, steamLogout } = await searchParams;
  return (
    <AuthLayout mode="login">
      <LoginForm
        emailConfirmation={emailConfirmation}
        nextPath={Array.isArray(next) ? next[0] : next}
        steamLogin={steamLogin}
        steamLogout={steamLogout}
      />
    </AuthLayout>
  );
}
