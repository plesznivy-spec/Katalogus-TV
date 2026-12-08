package hu.lemezkatalogus.viewer;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.List;

// Read-only provider for the application's own external-files directories.
public class CatalogFileProvider extends ContentProvider {
    static Uri uriFor(Context ctx,File file) {
        try{
            String canonical=file.getCanonicalPath();
            File[] dirs=ctx.getExternalFilesDirs(null);
            for(int i=0;i<dirs.length;i++)if(dirs[i]!=null&&
                file.getCanonicalFile().getParentFile().equals(dirs[i].getCanonicalFile()))
                return new Uri.Builder().scheme("content").authority("hu.lemezkatalogus.viewer.files")
                    .appendPath(String.valueOf(i)).appendPath(file.getName()).build();
        }catch(IOException ignored){}
        return null;
    }
    private File resolve(Uri uri)throws FileNotFoundException{
        try{
            List<String> segments=uri.getPathSegments();
            if(segments.size()!=2)throw new IOException();
            int i=Integer.parseInt(segments.get(0));
            File[] roots=getContext().getExternalFilesDirs(null);
            if(i<0||i>=roots.length||roots[i]==null)throw new IOException();
            File root=roots[i].getCanonicalFile(),f=new File(root,segments.get(1)).getCanonicalFile();
            if(!root.equals(f.getParentFile())||!f.isFile())throw new IOException();
            return f;
        }catch(Exception e){throw new FileNotFoundException("Érvénytelen fájl");}
    }
    @Override public boolean onCreate(){return true;}
    @Override public String getType(Uri uri){return "application/octet-stream";}
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        if(!"r".equals(mode))throw new FileNotFoundException("Csak olvasás");
        return ParcelFileDescriptor.open(resolve(uri),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Cursor query(Uri uri,String[] projection,String sel,String[] args,String sort){
        try{
            File f=resolve(uri);
            String[] cols=projection==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:projection;
            MatrixCursor c=new MatrixCursor(cols);Object[] values=new Object[cols.length];
            for(int j=0;j<cols.length;j++)values[j]=OpenableColumns.DISPLAY_NAME.equals(cols[j])?f.getName():OpenableColumns.SIZE.equals(cols[j])?f.length():null;
            c.addRow(values);return c;
        }catch(FileNotFoundException e){return null;}
    }
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
