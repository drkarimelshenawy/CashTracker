import importlib.util,json,pathlib,tempfile,unittest,zipfile

spec=importlib.util.spec_from_file_location("provision",pathlib.Path(__file__).with_name("provision-firebase-apk.py"))
mod=importlib.util.module_from_spec(spec);spec.loader.exec_module(mod)

class ProvisionTest(unittest.TestCase):
    def config(self):
        return {"project_info":{"project_id":mod.PROJECT,"project_number":mod.SENDER,"storage_bucket":"fixture"},
          "client":[{"client_info":{"android_client_info":{"package_name":mod.PACKAGE},"mobilesdk_app_id":mod.APP_ID},
                    "api_key":[{"current_key":"synthetic-key"}]}]}
    def fixture(self,root,signed=False):
        p=root/"input.apk"
        with zipfile.ZipFile(p,"w",compression=zipfile.ZIP_DEFLATED) as z:
            z.writestr("classes.dex",b"Lcom/cashtracker/app/CashApplication;"+mod.APP_ID.encode())
            z.writestr("resources.arsc",b"fixture")
            if signed:z.writestr("META-INF/CERT.SF","synthetic")
        c=root/"google-services.json";c.write_text(json.dumps(self.config()))
        return p,c
    def test_asset_and_offsets(self):
        with tempfile.TemporaryDirectory() as d:
            root=pathlib.Path(d);p,c=self.fixture(root);out=root/"output.apk"
            original=mod.layout(p)
            mod.provision(p,c,out)
            with zipfile.ZipFile(out) as z:
                v=json.loads(z.read(mod.ASSET));self.assertEqual(v["applicationId"],mod.APP_ID)
            after=mod.layout(out);self.assertTrue(all(after[k]==v for k,v in original.items()))
    def test_reject_wrong_project(self):
        d=self.config();d["project_info"]["project_id"]="wrong"
        with self.assertRaises(ValueError):mod.build_asset(d)
    def test_reject_signed(self):
        with tempfile.TemporaryDirectory() as d:
            root=pathlib.Path(d);p,c=self.fixture(root,True)
            with self.assertRaises(ValueError):mod.provision(p,c,root/"output.apk")
            self.assertFalse((root/"output.apk").exists())

if __name__=="__main__":unittest.main()
