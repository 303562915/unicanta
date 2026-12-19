import subprocess, pathlib, re, tempfile
path='composeApp/src/androidMain/kotlin/io/github/samolego/canta/core/AndroidCantaPlatform.kt'
base=subprocess.check_output(['git','show','HEAD:'+path]).decode('utf-8')
work=pathlib.Path(path).read_text(encoding='utf-8')
def replace_once(old,new):
    global base
    assert base.count(old)==1, repr(old)
    base=base.replace(old,new,1)
replace_once('    private var pendingImage: CompletableDeferred<Uri?>? = null', '    private var pendingImage: CompletableDeferred<Uri?>? = null\n    private var multipleImagePicker: ActivityResultLauncher<PickVisualMediaRequest>? = null\n    private var pendingImages: CompletableDeferred<List<Uri>?>? = null')
registration=re.search(r'        multipleImagePicker = activity.registerForActivityResult\(ActivityResultContracts.PickMultipleVisualMedia\(10\)\) \{ uris ->.*?\n        \}',work,re.S).group(0)
replace_once('        chatPhotoPermissionLauncher = activity.registerForActivityResult(', registration+'\n        chatPhotoPermissionLauncher = activity.registerForActivityResult(')
replace_once('        pendingImage = null\n        chatPhotoPermissionLauncher = null','        pendingImage = null\n        multipleImagePicker = null\n        pendingImages?.complete(null)\n        pendingImages = null\n        chatPhotoPermissionLauncher = null')
method=work[work.index('    override suspend fun pickImages():'):work.index('    override suspend fun pickImage():')]
replace_once('    override suspend fun pickImage():',method+'    override suspend fun pickImage():')
tmp=pathlib.Path(tempfile.gettempdir())/'unicanta-post-android-index.kt'
tmp.write_bytes(base.encode('utf-8'))
blob=subprocess.check_output(['git','hash-object','-w',str(tmp)]).decode().strip()
subprocess.run(['git','update-index','--cacheinfo','100644',blob,path],check=True)
print('Staged Android image picker only:',blob)
